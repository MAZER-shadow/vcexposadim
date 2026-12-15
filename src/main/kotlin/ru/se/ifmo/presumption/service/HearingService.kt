package ru.se.ifmo.presumption.service

import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.multipart.MultipartFile
import ru.se.ifmo.presumption.dbfn.HearingFunctionRepository
import ru.se.ifmo.presumption.domain.entity.Hearing
import ru.se.ifmo.presumption.domain.entity.HearingDocument
import ru.se.ifmo.presumption.domain.entity.HearingHistory
import ru.se.ifmo.presumption.domain.entity.HearingParticipantId
import ru.se.ifmo.presumption.domain.enums.AttendanceStatus
import ru.se.ifmo.presumption.domain.enums.HearingStatus
import ru.se.ifmo.presumption.domain.enums.RoleCode
import ru.se.ifmo.presumption.dto.AttendanceRequest
import ru.se.ifmo.presumption.dto.CancelHearingRequest
import ru.se.ifmo.presumption.dto.HearingFilter
import ru.se.ifmo.presumption.dto.HearingResultRequest
import ru.se.ifmo.presumption.dto.HearingView
import ru.se.ifmo.presumption.dto.PageRequest
import ru.se.ifmo.presumption.dto.PageResponse
import ru.se.ifmo.presumption.dto.PlanHearingRequest
import ru.se.ifmo.presumption.dto.RescheduleHearingRequest
import ru.se.ifmo.presumption.exception.BusinessRuleException
import ru.se.ifmo.presumption.exception.NotFoundException
import ru.se.ifmo.presumption.exception.ValidationException
import ru.se.ifmo.presumption.repository.CourtroomRepository
import ru.se.ifmo.presumption.repository.EmployeeRepository
import ru.se.ifmo.presumption.repository.EmployeeRoleRepository
import ru.se.ifmo.presumption.repository.HearingDocumentRepository
import ru.se.ifmo.presumption.repository.HearingHistoryRepository
import ru.se.ifmo.presumption.repository.HearingParticipantRepository
import ru.se.ifmo.presumption.repository.HearingRepository
import ru.se.ifmo.presumption.security.CurrentEmployee
import ru.se.ifmo.presumption.service.policy.CaseAccessPolicy
import ru.se.ifmo.presumption.service.policy.HearingStatusPolicy
import ru.se.ifmo.presumption.storage.FileStorageService
import ru.se.ifmo.presumption.storage.LoadedFile
import java.time.Instant

/**
 * Судебные заседания (UC-5): календарь, планирование, перенос, отмена, явка и результат.
 *
 * Планирование выполняет функция этапа 2 `fn_plan_hearing`. Конфликт судьи или зала
 * отклоняют ограничения расписания этапа 2 `ex_hearing_judge_time` и `ex_hearing_room_time`
 * (EXCLUDE): СУБД учитывает и незафиксированные строки, поэтому два параллельных запроса
 * на одно время не проходят оба.
 */
@Service
class HearingService(
    private val hearings: HearingRepository,
    private val participants: HearingParticipantRepository,
    private val functions: HearingFunctionRepository,
    private val documents: HearingDocumentRepository,
    private val history: HearingHistoryRepository,
    private val courtrooms: CourtroomRepository,
    private val employees: EmployeeRepository,
    private val employeeRoles: EmployeeRoleRepository,
    private val cases: CaseService,
    private val dictionary: DictionaryService,
    private val current: CurrentEmployee,
    private val access: CaseAccessPolicy,
    private val mapper: HearingMapper,
    private val notifications: NotificationService,
    private val storage: FileStorageService,
) {

    /** Календарь заседаний с фильтрами (FR-15). Следователь видит свои дела, прокурор — назначенные. */
    @Transactional(readOnly = true)
    fun calendar(filter: HearingFilter): PageResponse<HearingView> {
        val visible = access.visibleCaseIds()
        if (visible != null) {
            if (visible.isEmpty()) return PageResponse(emptyList(), filter.page, filter.size, 0, 0)
            val matched = hearings.findByCaseIdInOrderByStartsAtAsc(visible).filter { matches(it, filter) }
            return pageOf(matched, filter)
        }
        // Пустые границы периода заменяются широким интервалом: PostgreSQL не может
        // определить тип пустого параметра типа timestamp в тексте запроса
        val from = filter.from ?: Instant.EPOCH
        val to = filter.to ?: FAR_FUTURE
        val page = hearings.search(filter.judgeId, filter.courtroomId, filter.caseId, statusOf(filter), from, to, filter.paging().toPageable())
        val numbers = cases.caseNumbers(page.content.map { it.caseId })
        return PageResponse(mapper.toHearingViews(page.content, numbers), page.number, page.size, page.totalElements, page.totalPages)
    }

    /** Карточка заседания: участники с явкой и документы. */
    @Transactional(readOnly = true)
    fun get(id: Long): HearingView {
        val hearing = find(id)
        access.requireRead(cases.getEntity(hearing.caseId))
        return mapper.toHearingView(hearing, caseNumberOf(hearing))
    }

    /** Страница заседаний дела в хронологическом порядке — вкладка карточки дела (FR-18). */
    @Transactional(readOnly = true)
    fun listByCase(caseId: Long, paging: PageRequest): PageResponse<HearingView> {
        val entity = cases.getEntity(caseId)
        access.requireRead(entity)
        val page = hearings.findByCaseIdOrderByStartsAtAscHearingIdAsc(caseId, paging.toPageable())
        val views = mapper.toHearingViews(page.content, mapOf(caseId to entity.caseNumber))
        return PageResponse(views, page.number, page.size, page.totalElements, page.totalPages)
    }

    /**
     * Планирует заседание (FR-16, FR-17) функцией этапа 2 `fn_plan_hearing`: она создаёт
     * заседание, участников из лиц дела и уведомления участникам. Сервис проверяет ввод
     * и оповещает сотрудников с сигналом в реальном времени.
     */
    @PreAuthorize("hasAnyRole('COURT_CLERK','ADMIN')")
    @Transactional
    fun plan(request: PlanHearingRequest): HearingView {
        val me = current.requireId()
        val case = cases.getEntity(request.caseId)
        val status = dictionary.status(case.statusId).code
        if (status != "transferred_to_court" && status != "hearing") {
            throw BusinessRuleException("Заседание планируется для дела, переданного в суд (статус transferred_to_court или hearing)")
        }
        validateTime(request.startsAt, request.endsAt)
        requireFuture(request.startsAt)
        val judge = requireJudge(request.judgeId)
        val courtroom = requireCourtroom(request.courtroomId)

        val hearingId = functions.plan(
            request.caseId, judge, requireNotNull(courtroom.courtroomId), request.startsAt, request.endsAt, me,
        )
        val hearing = hearings.findById(hearingId).orElse(null)
            ?: throw IllegalStateException("Заседание не найдено после функции этапа 2 fn_plan_hearing")

        val event = recordEvent(hearing, EVENT_CREATED)
        notifications.notifyHearingEvent(
            hearing, event, EVENT_CREATED,
            "Назначено судебное заседание по делу ${case.caseNumber} на ${format(request.startsAt)}",
        )

        // Дело перешло к судебному рассмотрению
        if (status == "transferred_to_court") {
            cases.applyStatus(case, ru.se.ifmo.presumption.domain.enums.CaseStatusCode.HEARING)
        }
        return get(hearingId)
    }

    /** Переносит заседание на новое время (FR-16): статус «перенесено», прежнее время остаётся в аудите. */
    @PreAuthorize("hasAnyRole('COURT_CLERK','ADMIN')")
    @Transactional
    fun reschedule(id: Long, request: RescheduleHearingRequest): HearingView {
        val hearing = find(id)
        access.requireRead(cases.getEntity(hearing.caseId))
        validateTime(request.startsAt, request.endsAt)
        requireFuture(request.startsAt)
        HearingStatusPolicy.requireMove(hearing.status, HearingStatus.POSTPONED)

        val courtroomId = request.courtroomId ?: hearing.courtroomId
        requireCourtroom(courtroomId)

        hearing.startsAt = request.startsAt
        hearing.endsAt = request.endsAt
        hearing.courtroomId = courtroomId
        hearing.status = HearingStatus.POSTPONED
        val saved = hearings.saveAndFlush(hearing)

        val event = recordEvent(saved, EVENT_RESCHEDULED)
        notifications.notifyHearingEvent(
            saved, event, EVENT_RESCHEDULED,
            "Заседание перенесено на ${format(request.startsAt)}${request.reason?.let { ": $it" } ?: ""}",
        )
        return get(id)
    }

    /** Отменяет заседание (FR-16). Отменённое заседание освобождает слот судьи и зала. */
    @PreAuthorize("hasAnyRole('COURT_CLERK','ADMIN')")
    @Transactional
    fun cancel(id: Long, request: CancelHearingRequest): HearingView {
        val hearing = find(id)
        access.requireRead(cases.getEntity(hearing.caseId))
        HearingStatusPolicy.requireMove(hearing.status, HearingStatus.CANCELLED)

        hearing.status = HearingStatus.CANCELLED
        val saved = hearings.saveAndFlush(hearing)

        val event = recordEvent(saved, EVENT_CANCELLED)
        notifications.notifyHearingEvent(
            saved, event, EVENT_CANCELLED,
            "Заседание на ${format(saved.startsAt)} отменено${request.reason?.let { ": $it" } ?: ""}",
        )
        return get(id)
    }

    /** Фиксирует ответ участника о явке (FR-17). Прочтение уведомления явку не подтверждает. */
    @PreAuthorize("hasAnyRole('COURT_CLERK','ADMIN')")
    @Transactional
    fun recordAttendance(hearingId: Long, personId: Long, request: AttendanceRequest): HearingView {
        val me = current.requireId()
        val hearing = find(hearingId)
        if (hearing.status == HearingStatus.CANCELLED) throw BusinessRuleException("Заседание отменено")
        val status = AttendanceStatus.entries.firstOrNull { it.code == request.status.trim() && it != AttendanceStatus.PENDING }
            ?: throw ValidationException("Статус явки: confirmed, declined, present или absent")

        val participant = participants.findById(HearingParticipantId(hearingId, personId)).orElse(null)
            ?: throw NotFoundException("Участник не найден в этом заседании")
        participant.attendanceStatus = status
        participant.responseAt = Instant.now()
        participant.updatedBy = me
        participants.save(participant)
        return get(hearingId)
    }

    /** Фиксирует факт проведения и итог заседания (FR-18). */
    @PreAuthorize("hasAnyRole('JUDGE','COURT_CLERK')")
    @Transactional
    fun recordResult(id: Long, request: HearingResultRequest): HearingView {
        val hearing = find(id)
        HearingStatusPolicy.requireMove(hearing.status, HearingStatus.COMPLETED)
        hearing.status = HearingStatus.COMPLETED
        hearing.resultSummary = request.summary.trim()
        hearings.saveAndFlush(hearing)
        return get(id)
    }

    /** Прикрепляет документ к заседанию (FR-18): файл — в хранилище, метаданные — в базу. */
    @PreAuthorize("hasAnyRole('JUDGE','COURT_CLERK','ADMIN')")
    @Transactional
    fun attachDocument(id: Long, file: MultipartFile): HearingView {
        val me = current.requireId()
        find(id)
        if (file.isEmpty) throw ValidationException("Файл пуст")

        val stored = storage.store(file.bytes, file.originalFilename ?: "file", file.contentType ?: "", "hearing")
        try {
            documents.saveAndFlush(
                HearingDocument().also {
                    it.hearingId = id
                    it.originalName = stored.originalName
                    it.storagePath = stored.storagePath
                    it.mimeType = stored.mimeType
                    it.sizeBytes = stored.sizeBytes
                    it.checksumSha256 = stored.checksumSha256
                    it.uploadedBy = me
                },
            )
        } catch (e: RuntimeException) {
            storage.delete(stored.storagePath)
            throw e
        }
        return get(id)
    }

    /** Отдаёт документ заседания для просмотра. */
    @Transactional(readOnly = true)
    fun loadDocument(documentId: Long): LoadedFile {
        val document = documents.findById(documentId).orElse(null) ?: throw NotFoundException("Документ не найден")
        access.requireRead(cases.getEntity(find(document.hearingId).caseId))
        return storage.load(document.storagePath, document.originalName, document.mimeType, document.sizeBytes)
    }

    private fun recordEvent(hearing: Hearing, type: String): HearingHistory =
        history.save(
            HearingHistory().also {
                it.hearingId = hearing.hearingId!!
                it.eventType = type
                it.changedBy = current.idOrNull()
            },
        )

    private fun validateTime(startsAt: Instant, endsAt: Instant) {
        if (!endsAt.isAfter(startsAt)) throw ValidationException("Окончание заседания должно быть позже начала")
    }

    private fun requireFuture(startsAt: Instant) {
        if (!startsAt.isAfter(Instant.now())) throw BusinessRuleException("Заседание должно быть назначено на будущее время")
    }

    private fun requireJudge(employeeId: Long): Long {
        val judge = employees.findById(employeeId).orElse(null) ?: throw ValidationException("Судья не найден")
        if (!judge.isActive || employeeRoles.findRoleCodes(employeeId).none { it == RoleCode.JUDGE.code }) {
            throw ValidationException("Судебное заседание должен вести активный сотрудник с ролью JUDGE")
        }
        return employeeId
    }

    /** Проверяет, что зал существует и активен, и возвращает его. */
    private fun requireCourtroom(courtroomId: Long): ru.se.ifmo.presumption.domain.entity.Courtroom {
        val courtroom = courtrooms.findById(courtroomId).orElse(null) ?: throw ValidationException("Зал не найден")
        if (!courtroom.isActive) throw ValidationException("Зал не активен")
        return courtroom
    }

    /** Состояние из фильтра календаря по коду; пустой фильтр — любое состояние. */
    private fun statusOf(filter: HearingFilter): HearingStatus? {
        val code = filter.status?.trim().orEmpty()
        if (code.isEmpty()) return null
        return HearingStatus.entries.firstOrNull { it.code == code } ?: throw ValidationException("Неизвестное состояние заседания: $code")
    }

    private fun matches(hearing: Hearing, filter: HearingFilter): Boolean {
        if (filter.status?.trim().orEmpty().isNotEmpty() && hearing.status != statusOf(filter)) return false
        if (filter.judgeId != null && hearing.judgeId != filter.judgeId) return false
        if (filter.courtroomId != null && hearing.courtroomId != filter.courtroomId) return false
        if (filter.caseId != null && hearing.caseId != filter.caseId) return false
        if (filter.from != null && !hearing.endsAt.isAfter(filter.from)) return false
        if (filter.to != null && !hearing.startsAt.isBefore(filter.to)) return false
        return true
    }

    private fun pageOf(rows: List<Hearing>, filter: HearingFilter): PageResponse<HearingView> {
        val pageable = filter.paging().toPageable()
        // та же сортировка, что в запросе календаря: начало, затем идентификатор
        val ordered = rows.sortedWith(compareBy<Hearing> { it.startsAt }.thenBy { it.hearingId })
        val page = ordered.drop(pageable.pageNumber * pageable.pageSize).take(pageable.pageSize)
        val totalPages = if (rows.isEmpty()) 0 else (rows.size + pageable.pageSize - 1) / pageable.pageSize
        return PageResponse(mapper.toHearingViews(page, cases.caseNumbers(page.map { it.caseId })), pageable.pageNumber, pageable.pageSize, rows.size.toLong(), totalPages)
    }

    private fun format(instant: Instant): String =
        NotificationService.HEARING_TIME.format(instant) + " (" + java.time.ZoneId.systemDefault().id + ")"

    private fun find(id: Long): Hearing = hearings.findById(id).orElse(null) ?: throw NotFoundException("Заседание не найдено")

    private fun caseNumberOf(hearing: Hearing): String = cases.caseNumbers(listOf(hearing.caseId))[hearing.caseId] ?: ""

    companion object {
        const val EVENT_CREATED = "HEARING_CREATED"
        const val EVENT_RESCHEDULED = "HEARING_RESCHEDULED"
        const val EVENT_CANCELLED = "HEARING_CANCELLED"

        /** Верхняя граница «всё время», если период календаря не задан. */
        val FAR_FUTURE: Instant = Instant.parse("9999-12-31T00:00:00Z")
    }
}
