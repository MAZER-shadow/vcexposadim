package ru.se.ifmo.presumption.service

import jakarta.persistence.EntityManager
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import ru.se.ifmo.presumption.domain.entity.CriminalCase
import ru.se.ifmo.presumption.domain.enums.CaseStatusCode
import ru.se.ifmo.presumption.domain.enums.RoleCode
import ru.se.ifmo.presumption.dto.CaseCardView
import ru.se.ifmo.presumption.dto.CaseCountsView
import ru.se.ifmo.presumption.dto.CaseFilter
import ru.se.ifmo.presumption.dto.CaseView
import ru.se.ifmo.presumption.dto.ChangeCaseStatusRequest
import ru.se.ifmo.presumption.dto.CreateCaseRequest
import ru.se.ifmo.presumption.dto.PageResponse
import ru.se.ifmo.presumption.dto.StatusChangeView
import ru.se.ifmo.presumption.dto.UpdateCaseRequest
import ru.se.ifmo.presumption.dto.toResponse
import ru.se.ifmo.presumption.exception.BusinessRuleException
import ru.se.ifmo.presumption.exception.ConflictException
import ru.se.ifmo.presumption.exception.ForbiddenException
import ru.se.ifmo.presumption.exception.NotFoundException
import ru.se.ifmo.presumption.exception.ValidationException
import ru.se.ifmo.presumption.repository.CaseDeadlineRepository
import ru.se.ifmo.presumption.repository.CasePersonRepository
import ru.se.ifmo.presumption.repository.CaseStatusHistoryRepository
import ru.se.ifmo.presumption.repository.CriminalCaseRepository
import ru.se.ifmo.presumption.repository.DepartmentRepository
import ru.se.ifmo.presumption.repository.EmployeeRepository
import ru.se.ifmo.presumption.repository.EmployeeRoleRepository
import ru.se.ifmo.presumption.repository.EvidenceRepository
import ru.se.ifmo.presumption.repository.HearingRepository
import ru.se.ifmo.presumption.repository.ProsecutorAssignmentRepository
import ru.se.ifmo.presumption.security.CurrentEmployee
import ru.se.ifmo.presumption.service.policy.CaseAccessPolicy
import ru.se.ifmo.presumption.service.policy.CaseStatusPolicy
import java.time.Instant
import java.time.LocalDate
import java.util.Locale

/**
 * Реестр уголовных дел (UC-2): регистрация, карточка, реквизиты и статус.
 *
 * Дела создаёт следователь. Смена статуса идёт по стадиям жизненного цикла;
 * завершение и архивирование выполняет функция этапа 2 `fn_record_verdict` при регистрации
 * итогового приговора, поэтому здесь эти статусы недоступны.
 */
@Service
class CaseService(
    private val cases: CriminalCaseRepository,
    private val casePersons: CasePersonRepository,
    private val deadlines: CaseDeadlineRepository,
    private val history: CaseStatusHistoryRepository,
    private val evidence: EvidenceRepository,
    private val hearings: HearingRepository,
    private val assignments: ProsecutorAssignmentRepository,
    private val departments: DepartmentRepository,
    private val employees: EmployeeRepository,
    private val employeeRoles: EmployeeRoleRepository,
    private val dictionary: DictionaryService,
    private val current: CurrentEmployee,
    private val access: CaseAccessPolicy,
    private val mapper: CaseMapper,
    private val em: EntityManager,
) {

    /**
     * Реестр дел с фильтрами. Следователь видит свои дела, прокурор — назначенные ему:
     * отбор по идентификаторам ([CaseFilter.ids]) не расширяет доступ, а только сужает его.
     */
    @Transactional(readOnly = true)
    fun list(filter: CaseFilter): PageResponse<CaseView> {
        val pattern = filter.query?.trim()?.takeIf { it.isNotEmpty() }?.let { likePattern(it) }
        val pageable = filter.paging().toPageable()
        // Категорию можно задать кодом из справочника — интерфейс не знает идентификаторов строк справочника
        val categoryId = filter.categoryId ?: filter.categoryCode?.trim()?.takeIf { it.isNotEmpty() }?.let { dictionary.categoryId(it) }
        val statusCodes = statusCodesOf(filter.statusCode)

        val visibleIds = access.visibleCaseIds()
        if (visibleIds != null) {
            // Прокурор видит только назначенные ему дела — их немного, отбираем в памяти
            if (visibleIds.isEmpty()) return PageResponse(emptyList(), pageable.pageNumber, pageable.pageSize, 0, 0)
            val matched = cases.findAllById(visibleIds).filter { matches(it, statusCodes, filter, pattern, categoryId) }
            val page = matched.sortedWith(compareByDescending<CriminalCase> { it.registrationDate }.thenByDescending { it.caseId })
                .drop(pageable.pageNumber * pageable.pageSize).take(pageable.pageSize)
            return PageResponse(mapper.toCaseViews(page), pageable.pageNumber, pageable.pageSize, matched.size.toLong(), pages(matched.size, pageable.pageSize))
        }

        // До этой строки дошли те, кто видит все дела, и следователь: он видит только свои
        val seesEverything = access.seesAllCases()
        val investigatorId = if (!seesEverything) current.requireId() else filter.investigatorId
        return cases.search(statusCodes, investigatorId, categoryId, filter.ids, pattern, pageable).toResponse(mapper::toCaseView)
    }

    /**
     * Карточка дела: дело, назначенный прокурор, история статусов и числа записей для ярлыков вкладок.
     * Сами участники, сроки, доказательства и заседания каждая вкладка грузит своей страницей.
     */
    @Transactional(readOnly = true)
    fun getCard(id: Long): CaseCardView {
        val entity = getEntity(id)
        access.requireRead(entity)

        return CaseCardView(
            case = mapper.toCaseView(entity),
            prosecutorAssignment = assignments.findByCaseIdAndEndedAtIsNull(id)?.let(mapper::toAssignmentView),
            statusHistory = statusHistory(id),
            counts = CaseCountsView(
                persons = casePersons.countByIdCaseId(id),
                deadlines = deadlines.countByCaseId(id),
                evidence = evidence.countByCaseId(id),
                hearings = hearings.countByCaseId(id),
            ),
        )
    }

    /** История изменения статусов дела; пишется триггером этапа 2. */
    @Transactional(readOnly = true)
    fun statusHistory(id: Long): List<StatusChangeView> {
        access.requireRead(getEntity(id))
        return mapper.toStatusChangeViews(history.findByCaseIdOrderByHistoryIdAsc(id))
    }

    /** Регистрирует дело с уникальным номером (FR-03). Новое дело всегда в статусе `registered`. */
    @PreAuthorize("hasAnyRole('INVESTIGATOR','ADMIN')")
    @Transactional
    fun create(request: CreateCaseRequest): CaseView {
        val me = current.requirePrincipal()
        val roles = me.roles
        val isAdmin = RoleCode.ADMIN.code in roles

        val investigatorId = request.investigatorId ?: me.id
        if (investigatorId != me.id && !isAdmin) throw ForbiddenException("Назначить следователем другого сотрудника может только администратор")
        if (investigatorId != me.id) {
            val investigator = employees.findById(investigatorId).orElse(null) ?: throw ValidationException("Следователь не найден")
            if (!investigator.isActive || employeeRoles.findRoleCodes(investigatorId).none { it == RoleCode.INVESTIGATOR.code }) {
                throw ValidationException("Указанный сотрудник не является активным следователем")
            }
        } else if (RoleCode.INVESTIGATOR.code !in roles) {
            throw ValidationException("Дело регистрирует следователь; администратор указывает следователя в поле investigatorId")
        }

        val registrationDate = request.registrationDate ?: LocalDate.now()
        validateDates(registrationDate, request.investigationDeadline, request.limitationDate)

        val number = request.caseNumber.trim()
        cases.findByCaseNumber(number)?.let { throw ConflictException("Дело с номером «$number» уже зарегистрировано") }
        val categoryId = dictionary.categoryId(request.categoryCode)

        val departmentId = request.departmentId
            ?: employees.findById(investigatorId).orElse(null)?.departmentId
            ?: departments.findByDepartmentType("investigation")?.departmentId
            ?: throw ValidationException("Не найдено подразделение для дела")

        val saved = cases.saveAndFlush(
            CriminalCase().also {
                it.caseNumber = number
                it.registrationDate = registrationDate
                it.articleCode = request.articleCode.trim()
                it.categoryId = categoryId
                it.statusId = dictionary.statusId(CaseStatusCode.REGISTERED)
                it.investigatorId = investigatorId
                it.departmentId = departmentId
                it.investigationDeadline = request.investigationDeadline
                it.limitationDate = request.limitationDate
                it.shortDescription = request.shortDescription?.trim()?.ifBlank { null }
            },
        )
        return mapper.toCaseView(saved)
    }

    /** Изменяет реквизиты дела: статью, категорию, сроки и описание. Номер и статус не меняются. */
    @PreAuthorize("hasAnyRole('INVESTIGATOR','ADMIN')")
    @Transactional
    fun update(id: Long, request: UpdateCaseRequest): CaseView {
        val entity = getEntity(id)
        access.requireEdit(entity)
        validateDates(entity.registrationDate, request.investigationDeadline, request.limitationDate)

        entity.articleCode = request.articleCode.trim()
        entity.categoryId = dictionary.categoryId(request.categoryCode)
        entity.investigationDeadline = request.investigationDeadline
        entity.limitationDate = request.limitationDate
        entity.shortDescription = request.shortDescription?.trim()?.ifBlank { null }
        entity.updatedAt = Instant.now()
        return mapper.toCaseView(cases.saveAndFlush(entity))
    }

    /**
     * Сменяет статус дела по жизненному циклу (FR-04).
     *
     * Из `registered` и `investigation` дело двигает следователь, который его ведёт;
     * в `hearing` — секретарь суда, судья или администратор. Статусы `completed` и `archived`
     * здесь недоступны: обе ставит функция этапа 2 `fn_record_verdict` при регистрации приговора.
     */
    @PreAuthorize("hasAnyRole('INVESTIGATOR','COURT_CLERK','JUDGE','ADMIN')")
    @Transactional
    fun changeStatus(id: Long, request: ChangeCaseStatusRequest): CaseView {
        val me = current.requirePrincipal()
        val roles = me.roles
        val isAdmin = RoleCode.ADMIN.code in roles
        val target = parseStatus(request.statusCode)

        if (target == CaseStatusCode.COMPLETED || target == CaseStatusCode.ARCHIVED) {
            throw BusinessRuleException(
                if (target == CaseStatusCode.COMPLETED) "Дело завершается регистрацией итогового приговора" else "Дело попадает в архив вместе с регистрацией итогового приговора",
            )
        }

        val entity = getEntity(id)
        CaseStatusPolicy.requireMove(statusOf(entity), target)

        val allowed = when (target) {
            CaseStatusCode.INVESTIGATION, CaseStatusCode.TRANSFERRED_TO_COURT -> {
                if (!isAdmin && (RoleCode.INVESTIGATOR.code !in roles || entity.investigatorId != me.id)) {
                    throw ForbiddenException("Двигать дело по стадии может только следователь, который его ведёт, или администратор")
                }
                true
            }
            CaseStatusCode.HEARING -> roles.any { it == RoleCode.COURT_CLERK.code || it == RoleCode.JUDGE.code || it == RoleCode.ADMIN.code }
            else -> false
        }
        if (!allowed) throw ForbiddenException("Недостаточно полномочий для перевода дела в статус ${target.code}")

        return mapper.toCaseView(applyStatus(entity, target))
    }

    /**
     * Переводит дело на следующую стадию без проверки роли.
     * Для операций, у которых право уже проверено своим способом: планирование заседания.
     */
    @Transactional
    fun applyStatus(entity: CriminalCase, target: CaseStatusCode): CriminalCase {
        val from = statusOf(entity)
        CaseStatusPolicy.requireMove(from, target)
        entity.statusId = dictionary.statusId(target)
        entity.updatedAt = Instant.now()
        val saved = cases.saveAndFlush(entity)
        em.refresh(saved)
        return saved
    }

    /** Дело по идентификатору или ошибка «не найдено». */
    fun getEntity(id: Long): CriminalCase = cases.findById(id).orElse(null) ?: throw NotFoundException("Дело не найдено")

    /** Номера дел по идентификаторам — для карточек доказательств и заседаний. */
    fun caseNumbers(ids: Collection<Long>): Map<Long, String> {
        val unique = ids.distinct()
        if (unique.isEmpty()) return emptyMap()
        return cases.findAllById(unique).mapNotNull { c -> c.caseId?.let { it to c.caseNumber } }.toMap()
    }

    private fun statusOf(entity: CriminalCase): CaseStatusCode =
        CaseStatusCode.entries.firstOrNull { it.code == dictionary.status(entity.statusId).code }
            ?: throw IllegalStateException("Неизвестный статус дела")

    private fun parseStatus(code: String): CaseStatusCode =
        CaseStatusCode.entries.firstOrNull { it.code == code.trim() } ?: throw ValidationException("Неизвестный статус дела: $code")

    private fun validateDates(registration: LocalDate, investigationDeadline: LocalDate?, limitationDate: LocalDate?) {
        if (investigationDeadline != null && investigationDeadline.isBefore(registration)) {
            throw ValidationException("Срок расследования не может быть раньше даты регистрации")
        }
        if (limitationDate != null && limitationDate.isBefore(registration)) {
            throw ValidationException("Срок давности не может быть раньше даты регистрации")
        }
    }

    /** Те же фильтры, что и в запросе реестра, — для дел, отобранных в памяти (прокурор видит только назначенные ему). */
    private fun matches(entity: CriminalCase, statusCodes: List<String>?, filter: CaseFilter, pattern: String?, categoryId: Long?): Boolean {
        if (statusCodes != null && dictionary.status(entity.statusId).code !in statusCodes) return false
        if (!filter.ids.isNullOrEmpty() && entity.caseId !in filter.ids) return false
        if (filter.investigatorId != null && entity.investigatorId != filter.investigatorId) return false
        if (categoryId != null && entity.categoryId != categoryId) return false
        if (pattern != null) {
            val text = (entity.caseNumber + " " + (entity.shortDescription ?: "")).lowercase(Locale.ROOT)
            if (!text.contains(pattern.trim('%'))) return false
        }
        return true
    }

    /** Коды статусов из фильтра — один или несколько через запятую; `null` — фильтра по статусу нет. */
    private fun statusCodesOf(statusCode: String?): List<String>? =
        statusCode?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.takeIf { it.isNotEmpty() }


    private fun pages(total: Int, size: Int): Int = if (total == 0) 0 else (total + size - 1) / size
}
