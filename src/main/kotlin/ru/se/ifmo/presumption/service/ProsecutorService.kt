package ru.se.ifmo.presumption.service

import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import ru.se.ifmo.presumption.dbfn.ProsecutorCandidateRow
import ru.se.ifmo.presumption.dbfn.ProsecutorFunctionRepository
import ru.se.ifmo.presumption.domain.entity.ProsecutorCategory
import ru.se.ifmo.presumption.domain.entity.ProsecutorCategoryId
import ru.se.ifmo.presumption.domain.entity.ProsecutorProfile
import ru.se.ifmo.presumption.domain.entity.fullNameOf
import ru.se.ifmo.presumption.domain.enums.RoleCode
import ru.se.ifmo.presumption.dto.AssignmentView
import ru.se.ifmo.presumption.dto.AssignProsecutorRequest
import ru.se.ifmo.presumption.dto.CodeNameView
import ru.se.ifmo.presumption.dto.PageRequest
import ru.se.ifmo.presumption.dto.PageResponse
import ru.se.ifmo.presumption.dto.ProsecutorCandidateView
import ru.se.ifmo.presumption.dto.ProsecutorProfileView
import ru.se.ifmo.presumption.dto.RecommendationView
import ru.se.ifmo.presumption.dto.UpdateProsecutorProfileRequest
import ru.se.ifmo.presumption.exception.BusinessRuleException
import ru.se.ifmo.presumption.exception.NotFoundException
import ru.se.ifmo.presumption.exception.ValidationException
import ru.se.ifmo.presumption.repository.CaseCategoryRepository
import ru.se.ifmo.presumption.repository.EmployeeRepository
import ru.se.ifmo.presumption.repository.EmployeeRoleRepository
import ru.se.ifmo.presumption.repository.ProsecutorAssignmentRepository
import ru.se.ifmo.presumption.repository.ProsecutorCategoryRepository
import ru.se.ifmo.presumption.repository.ProsecutorListRow
import ru.se.ifmo.presumption.repository.ProsecutorProfileRepository
import ru.se.ifmo.presumption.security.CurrentEmployee
import ru.se.ifmo.presumption.service.policy.CaseAccessPolicy

/**
 * Прокуроры (UC-4): профили, рекомендации и назначения.
 *
 * Кандидатов подбирает и назначение выполняет этап 2 — функции `fn_recommend_prosecutor`
 * и `fn_assign_prosecutor`. Сервис лишь передаёт им параметры: кто назначает, берётся
 * из сессии, а не из запроса.
 */
@Service
class ProsecutorService(
    private val profiles: ProsecutorProfileRepository,
    private val prosecutorCategories: ProsecutorCategoryRepository,
    private val assignments: ProsecutorAssignmentRepository,
    private val functions: ProsecutorFunctionRepository,
    private val employees: EmployeeRepository,
    private val employeeRoles: EmployeeRoleRepository,
    private val categories: CaseCategoryRepository,
    private val cases: CaseService,
    private val caseMapper: CaseMapper,
    private val current: CurrentEmployee,
    private val access: CaseAccessPolicy,
) {

    /** Страница списка прокуроров с поиском по ФИО; данные страницы читаются несколькими запросами на весь список. */
    @Transactional(readOnly = true)
    fun listProfiles(query: String?, paging: PageRequest): PageResponse<ProsecutorProfileView> {
        val needle = query?.trim()?.takeIf { it.isNotEmpty() }?.let(::likePattern)
        val page = profiles.searchRows(needle, paging.toPageable())
        return PageResponse(toViews(page.content), page.number, page.size, page.totalElements, page.totalPages)
    }

    /** Профиль одного прокурора. */
    @Transactional(readOnly = true)
    fun getProfile(employeeId: Long): ProsecutorProfileView =
        toViews(listOf(profiles.findRowByEmployeeId(employeeId) ?: throw NotFoundException("Профиль прокурора не найден"))).first()

    /** Ведёт специализацию, доступность и лимит нагрузки прокурора (FR-12). */
    @PreAuthorize("hasAnyRole('PROSECUTOR_HEAD','ADMIN')")
    @Transactional
    fun updateProfile(employeeId: Long, request: UpdateProsecutorProfileRequest): ProsecutorProfileView {
        val employee = employees.findById(employeeId).orElse(null) ?: throw NotFoundException("Сотрудник не найден")
        if (!employee.isActive || employeeRoles.findRoleCodes(employeeId).none { it == RoleCode.PROSECUTOR.code }) {
            throw ValidationException("Профиль можно завести только активному сотруднику с ролью PROSECUTOR")
        }
        val categoryIds: List<Long> = request.categoryCodes.map {
            categories.findByCode(it.trim())?.categoryId ?: throw ValidationException("Неизвестная категория дела: $it")
        }

        val profile = profiles.findById(employeeId).orElse(null) ?: ProsecutorProfile().also { it.employeeId = employeeId }
        profile.maxActiveCases = request.maxActiveCases
        profile.isAvailable = request.available
        profile.specializationNote = request.specializationNote?.trim()?.ifBlank { null }
        profiles.saveAndFlush(profile)

        prosecutorCategories.deleteByIdEmployeeId(employeeId)
        categoryIds.forEach { categoryId ->
            prosecutorCategories.save(ProsecutorCategory().also { it.id = ProsecutorCategoryId(employeeId, categoryId) })
        }
        return getProfile(employeeId)
    }

    /** Подбирает кандидатов через `fn_recommend_prosecutor` (FR-13). */
    @PreAuthorize("hasAnyRole('PROSECUTOR_HEAD','ADMIN')")
    @Transactional(readOnly = true)
    fun recommend(caseId: Long): RecommendationView {
        cases.getEntity(caseId)
        val candidates = functions.recommend(caseId).map { it.toView() }
        val message = if (candidates.isEmpty()) {
            "Подходящих кандидатов нет: прокуроры недоступны, исчерпали лимит дел или не имеют нужной специализации"
        } else {
            null
        }
        return RecommendationView(caseId, candidates.firstOrNull(), candidates, message)
    }

    /**
     * Назначает прокурора через `fn_assign_prosecutor` (FR-14).
     *
     * Если выбран не первый рекомендованный кандидат, причина обязательна:
     * ручной выбор должен быть объяснён. Функция этапа 2 дополнительно проверяет
     * роль назначающего, доступность и нагрузку прокурора и специализацию.
     */
    @PreAuthorize("hasAnyRole('PROSECUTOR_HEAD','ADMIN')")
    @Transactional
    fun assign(caseId: Long, request: AssignProsecutorRequest): AssignmentView {
        val me = current.requireId()
        cases.getEntity(caseId)

        val recommended = functions.recommend(caseId)
        if (recommended.isEmpty()) throw BusinessRuleException("Нет доступных кандидатов на назначение")
        val reason = request.reason?.trim()?.ifBlank { null }
        if (request.prosecutorId != recommended.first().prosecutorId && reason == null) {
            throw ValidationException("Выбран кандидат, отличный от первого рекомендованного: укажите причину")
        }

        val assignmentId = functions.assign(caseId, request.prosecutorId, me, reason)
        val saved = assignments.findById(assignmentId).orElse(null) ?: throw NotFoundException("Назначение не создано")
        return caseMapper.toAssignmentView(saved)
    }

    /** История назначений по делу, включая закрытые. */
    @Transactional(readOnly = true)
    fun assignmentHistory(caseId: Long): List<AssignmentView> {
        access.requireRead(cases.getEntity(caseId))
        return caseMapper.toAssignmentViews(assignments.findByCaseIdOrderByAssignedAtDesc(caseId))
    }

    /**
     * Профили списком: специализации и нагрузка всех прокуроров читаются двумя запросами
     * на весь список, а не двумя на каждого.
     */
    private fun toViews(rows: List<ProsecutorListRow>): List<ProsecutorProfileView> {
        val ids = rows.map { it.employeeId }
        if (ids.isEmpty()) return emptyList()
        val categories = prosecutorCategories.findCategoriesByEmployeeIds(ids).groupBy({ it.employeeId })
        val load = assignments.countActiveByProsecutorIds(ids).associate { it.prosecutorId to it.activeAssignments }
        return rows.map { row ->
            ProsecutorProfileView(
                employeeId = row.employeeId,
                fullName = fullNameOf(row.lastName, row.firstName, row.middleName),
                maxActiveCases = row.maxActiveCases,
                available = row.isAvailable,
                specializationNote = row.specializationNote,
                categories = categories[row.employeeId].orEmpty().map { CodeNameView(it.code, it.name) },
                activeAssignments = load[row.employeeId] ?: 0,
                active = row.isActive,
            )
        }
    }

    private fun ProsecutorCandidateRow.toView() = ProsecutorCandidateView(prosecutorId, fullName, activeCases, maxActiveCases, specializationMatch)
}
