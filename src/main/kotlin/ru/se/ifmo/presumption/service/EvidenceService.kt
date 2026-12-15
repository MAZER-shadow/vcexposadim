package ru.se.ifmo.presumption.service

import jakarta.persistence.EntityManager
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.multipart.MultipartFile
import ru.se.ifmo.presumption.domain.entity.Evidence
import ru.se.ifmo.presumption.domain.entity.EvidenceFile
import ru.se.ifmo.presumption.domain.entity.Notification
import ru.se.ifmo.presumption.domain.enums.AdmissibilityStatus
import ru.se.ifmo.presumption.domain.enums.DeliveryStatus
import ru.se.ifmo.presumption.domain.enums.RoleCode
import ru.se.ifmo.presumption.dbfn.EvidenceFunctionRepository
import ru.se.ifmo.presumption.dto.ChangeAdmissibilityRequest
import ru.se.ifmo.presumption.dto.CreateEvidenceRequest
import ru.se.ifmo.presumption.dto.EvidenceView
import ru.se.ifmo.presumption.dto.PageRequest
import ru.se.ifmo.presumption.dto.PageResponse
import ru.se.ifmo.presumption.dto.RegisterLossRequest
import ru.se.ifmo.presumption.dto.TransferEvidenceRequest
import ru.se.ifmo.presumption.exception.BusinessRuleException
import ru.se.ifmo.presumption.exception.ConflictException
import ru.se.ifmo.presumption.exception.ForbiddenException
import ru.se.ifmo.presumption.exception.NotFoundException
import ru.se.ifmo.presumption.exception.ValidationException
import ru.se.ifmo.presumption.repository.EmployeeRepository
import ru.se.ifmo.presumption.repository.EvidenceFileRepository
import ru.se.ifmo.presumption.repository.EvidenceRepository
import ru.se.ifmo.presumption.repository.NotificationRepository
import ru.se.ifmo.presumption.security.CurrentEmployee
import ru.se.ifmo.presumption.service.policy.CaseAccessPolicy
import ru.se.ifmo.presumption.storage.FileStorageService
import ru.se.ifmo.presumption.storage.LoadedFile
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * Доказательства (UC-3): регистрация, файлы, передача, допуск и утеря.
 *
 * Передача выполняется функцией этапа 2 `fn_transfer_evidence`: она создаёт запись
 * о передаче, а триггеры проверяют держателя и обновляют место хранения.
 */
@Service
class EvidenceService(
    private val evidence: EvidenceRepository,
    private val files: EvidenceFileRepository,
    private val employees: EmployeeRepository,
    private val functions: EvidenceFunctionRepository,
    private val cases: CaseService,
    private val dictionary: DictionaryService,
    private val current: CurrentEmployee,
    private val access: CaseAccessPolicy,
    private val mapper: EvidenceMapper,
    private val storage: FileStorageService,
    private val alerts: NotificationRepository,
    private val em: EntityManager,
) {

    /** Страница доказательств дела без файлов и передач — вкладка карточки дела. */
    @Transactional(readOnly = true)
    fun listByCase(caseId: Long, paging: PageRequest): PageResponse<EvidenceView> {
        val entity = cases.getEntity(caseId)
        access.requireRead(entity)
        val page = evidence.findByCaseIdOrderByReceivedAtDescEvidenceIdDesc(caseId, paging.toPageable())
        val views = mapper.toEvidenceViews(page.content, mapOf(caseId to entity.caseNumber))
        return PageResponse(views, page.number, page.size, page.totalElements, page.totalPages)
    }

    /** Карточка доказательства: файлы и вся цепочка владения. */
    @Transactional(readOnly = true)
    fun get(id: Long): EvidenceView {
        val entity = find(id)
        access.requireRead(cases.getEntity(entity.caseId))
        return mapper.toEvidenceView(entity, caseNumberOf(entity))
    }

    /** Регистрирует доказательство (FR-07). Регистратор становится первым держателем. */
    @PreAuthorize("hasAnyRole('INVESTIGATOR','EVIDENCE_OFFICER','ADMIN')")
    @Transactional
    fun create(request: CreateEvidenceRequest): EvidenceView {
        val me = current.requireId()
        val case = cases.getEntity(request.caseId)
        requireEvidenceEdit(case)

        val receivedAt = request.receivedAt ?: Instant.now()
        if (request.storageExpiresAt != null && request.storageExpiresAt.isBefore(receivedAt.atZone(java.time.ZoneOffset.UTC).toLocalDate())) {
            throw ValidationException("Срок хранения не может быть раньше даты получения")
        }

        val saved = evidence.saveAndFlush(
            Evidence().also {
                it.caseId = request.caseId
                it.evidenceTypeId = dictionary.evidenceTypeId(request.evidenceTypeCode)
                it.description = request.description.trim()
                it.receivedAt = receivedAt
                it.registeredBy = me
                it.currentCustodianId = me
                it.currentLocation = request.location.trim()
                it.storageExpiresAt = request.storageExpiresAt
            },
        )
        return mapper.toEvidenceView(saved, case.caseNumber)
    }

    /**
     * Передаёт доказательство новому держателю (FR-08, NFR-06).
     *
     * Строка доказательства блокируется до конца транзакции: два параллельных запроса
     * выстраиваются в очередь, и второй уже видит нового держателя и получает отказ.
     */
    @PreAuthorize("hasAnyRole('INVESTIGATOR','EVIDENCE_OFFICER')")
    @Transactional
    fun transfer(id: Long, request: TransferEvidenceRequest): EvidenceView {
        val me = current.requireId()
        val entity = evidence.findByIdForUpdate(id) ?: throw NotFoundException("Доказательство не найдено")
        access.requireRead(cases.getEntity(entity.caseId))

        if (entity.currentCustodianId != me) throw ConflictException("Передать доказательство может только текущий держатель")
        if (entity.lostAt != null) throw BusinessRuleException("Утерянное доказательство передать нельзя")

        val recipient = employees.findById(request.toEmployeeId).orElse(null) ?: throw ValidationException("Получатель не найден")
        if (!recipient.isActive) throw ValidationException("Получатель неактивен")
        if (request.toEmployeeId == me) throw ValidationException("Отправитель и получатель должны различаться")

        functions.transfer(id, request.toEmployeeId, request.toLocation.trim(), request.note?.trim()?.ifBlank { null })

        // Держателя и место хранения поменяла функция — перечитываем строку
        em.refresh(entity)
        return mapper.toEvidenceView(entity, caseNumberOf(entity))
    }

    /** Меняет статус допуска с обязательным основанием (FR-09). Прежние значения остаются в аудите. */
    @PreAuthorize("hasAnyRole('INVESTIGATOR','EVIDENCE_OFFICER','ADMIN')")
    @Transactional
    fun changeAdmissibility(id: Long, request: ChangeAdmissibilityRequest): EvidenceView {
        val entity = find(id)
        access.requireRead(cases.getEntity(entity.caseId))

        val target = AdmissibilityStatus.entries.firstOrNull { it.code == request.status.trim() && it != AdmissibilityStatus.UNDER_REVIEW }
            ?: throw ValidationException("Новый статус допуска: admitted или excluded")
        val reason = request.reason.trim()
        if (reason.isEmpty()) throw ValidationException("Укажите основание изменения статуса допуска")

        entity.admissibilityStatus = target
        entity.admissibilityReason = reason
        entity.statusUpdatedAt = Instant.now()
        return mapper.toEvidenceView(evidence.saveAndFlush(entity), caseNumberOf(entity))
    }

    /** Регистрирует утерю доказательства (FR-11) и уведомляет держателя. Утерянное нельзя передать. */
    @PreAuthorize("hasAnyRole('INVESTIGATOR','EVIDENCE_OFFICER','ADMIN')")
    @Transactional
    fun registerLoss(id: Long, request: RegisterLossRequest): EvidenceView {
        val me = current.requireId()
        val entity = evidence.findByIdForUpdate(id) ?: throw NotFoundException("Доказательство не найдено")
        access.requireRead(cases.getEntity(entity.caseId))
        if (entity.lostAt != null) throw BusinessRuleException("Утеря уже зарегистрирована")

        entity.lostAt = Instant.now()
        entity.lossNote = request.note.trim()
        entity.lossRegisteredBy = me
        val saved = evidence.saveAndFlush(entity)

        // описание часто заканчивается точкой — вторая точка в тексте напоминания не нужна
        createAlert(
            saved.currentCustodianId,
            SUBJECT_LOSS,
            "Зарегистрирована утеря доказательства: ${saved.description.trimEnd('.')}. ${saved.lossNote}",
            saved.evidenceId!!,
        )
        return mapper.toEvidenceView(saved, caseNumberOf(saved))
    }

    /** Прикрепляет файл к доказательству (FR-10): файл — в хранилище, метаданные — в базу. */
    @PreAuthorize("hasAnyRole('INVESTIGATOR','EVIDENCE_OFFICER','ADMIN')")
    @Transactional
    fun attachFile(id: Long, file: MultipartFile): EvidenceView {
        val me = current.requireId()
        val entity = find(id)
        requireEvidenceEdit(cases.getEntity(entity.caseId))
        if (file.isEmpty) throw ValidationException("Файл пуст")

        val stored = storage.store(file.bytes, file.originalFilename ?: "file", file.contentType ?: "", "evidence")
        try {
            files.saveAndFlush(
                EvidenceFile().also {
                    it.evidenceId = id
                    it.originalName = stored.originalName
                    it.storagePath = stored.storagePath
                    it.mimeType = stored.mimeType
                    it.sizeBytes = stored.sizeBytes
                    it.checksumSha256 = stored.checksumSha256
                    it.uploadedBy = me
                },
            )
        } catch (e: RuntimeException) {
            // Запись в базу не удалась — файл не должен остаться без владельца
            storage.delete(stored.storagePath)
            throw e
        }
        return get(id)
    }

    /** Отдаёт файл доказательства для просмотра. */
    @Transactional(readOnly = true)
    fun loadFile(fileId: Long): LoadedFile {
        val file = files.findById(fileId).orElse(null) ?: throw NotFoundException("Файл не найден")
        val entity = find(file.evidenceId)
        access.requireRead(cases.getEntity(entity.caseId))
        return storage.load(file.storagePath, file.originalName, file.mimeType, file.sizeBytes)
    }

    /**
     * Создаёт напоминания об истекающем сроке хранения (FR-11) — по одному на доказательство.
     * Вызывается суточной задачей; повторные запуски ничего не дублируют.
     */
    @Transactional
    fun createStorageExpiryNotifications(today: LocalDate): Int {
        val expiring = evidence.findByLostAtIsNullAndStorageExpiresAtBetween(today, today.plusDays(3L))
        var created = 0
        for (entity in expiring) {
            val evidenceId = entity.evidenceId ?: continue
            if (alerts.existsByEvidenceIdAndRecipientEmployeeIdAndSubject(evidenceId, entity.currentCustodianId, SUBJECT_STORAGE)) continue
            createAlert(
                entity.currentCustodianId,
                SUBJECT_STORAGE,
                "Срок хранения доказательства истекает ${entity.storageExpiresAt?.format(DateTimeFormatter.ofPattern("dd.MM.yyyy"))}: ${entity.description}",
                evidenceId,
            )
            created++
        }
        return created
    }

    /** Право менять доказательства дела: сотрудник хранения и администратор — в любом деле, следователь — в своём. */
    private fun requireEvidenceEdit(case: ru.se.ifmo.presumption.domain.entity.CriminalCase) {
        val roles = current.roles()
        val allowed = RoleCode.ADMIN.code in roles || RoleCode.EVIDENCE_OFFICER.code in roles ||
            (RoleCode.INVESTIGATOR.code in roles && case.investigatorId == current.idOrNull())
        if (!allowed) throw ForbiddenException("Менять доказательства этого дела может сотрудник хранения, администратор или следователь, который его ведёт")
    }

    /** Уведомление сотруднику о хранении или утере; остаётся в `notifications`, пока его не прочтут. */
    private fun createAlert(employeeId: Long, subject: String, body: String, evidenceId: Long) {
        alerts.save(
            Notification().also {
                it.recipientEmployeeId = employeeId
                it.evidenceId = evidenceId
                it.subject = subject
                it.body = body
                it.deliveryStatus = DeliveryStatus.CREATED
            },
        )
    }

    private fun find(id: Long): Evidence = evidence.findById(id).orElse(null) ?: throw NotFoundException("Доказательство не найдено")

    private fun caseNumberOf(entity: Evidence): String = cases.caseNumbers(listOf(entity.caseId))[entity.caseId] ?: ""

    companion object {
        const val SUBJECT_STORAGE = "Истекает срок хранения доказательства"
        const val SUBJECT_LOSS = "Зарегистрирована утеря доказательства"
    }
}
