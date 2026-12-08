package ru.se.ifmo.presumption.service

import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import ru.se.ifmo.presumption.dbfn.ProsecutorCandidateRow
import ru.se.ifmo.presumption.dbfn.ProsecutorFunctionRepository
import ru.se.ifmo.presumption.domain.entity.ProsecutorCategory
import ru.se.ifmo.presumption.domain.entity.ProsecutorCategoryId
import ru.se.ifmo.presumption.domain.entity.ProsecutorProfile
import ru.se.ifmo.presumption.domain.enums.RoleCode
import ru.se.ifmo.presumption.dto.AssignmentView
import ru.se.ifmo.presumption.dto.AssignProsecutorRequest
import ru.se.ifmo.presumption.dto.CodeNameView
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
import ru.se.ifmo.presumption.repository.ProsecutorProfileRepository
import ru.se.ifmo.presumption.security.CurrentEmployee
import ru.se.ifmo.presumption.service.policy.CaseAccessPolicy
import java.util.Locale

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

    /** Профили всех прокуроров. */
    @Transactional(readOnly = true)
    fun listProfiles(query: String?): List<ProsecutorProfileView> {
        val needle = query?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return profiles.findAll()
            .map { toView(it) }
            .filter { needle.isEmpty() || it.fullName.lowercase(Locale.ROOT).contains(needle) }
            .sortedBy { it.fullName }
    }

    /** Профиль одного прокурора. */
    @Transactional(readOnly = true)
    fun getProfile(employeeId: Long): ProsecutorProfileView =
        toView(profiles.findById(employeeId).orElse(null) ?: throw NotFoundException("Профиль прокурора не найден"))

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
        val saved = profiles.saveAndFlush(profile)

        prosecutorCategories.deleteByIdEmployeeId(employeeId)
        categoryIds.forEach { categoryId ->
            prosecutorCategories.save(ProsecutorCategory().also { it.id = ProsecutorCategoryId(employeeId, categoryId) })
        }
        return toView(saved)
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

    private fun toView(profile: ProsecutorProfile): ProsecutorProfileView {
        val employeeId = profile.employeeId
        val categoryCodes = prosecutorCategories.findCategoryCodes(employeeId).sorted()
        val names = categories.findAll().associate { it.code to it.name }
        return ProsecutorProfileView(
            employeeId = employeeId,
            fullName = employeeName(employeeId),
            maxActiveCases = profile.maxActiveCases,
            available = profile.isAvailable,
            specializationNote = profile.specializationNote,
            categories = categoryCodes.map { CodeNameView(it, names[it] ?: it) },
            activeAssignments = assignments.countByProsecutorIdAndEndedAtIsNull(employeeId),
            active = employees.findById(employeeId).map { it.isActive }.orElse(false),
        )
    }

    /** ФИО сотрудника или пустая строка, если он не найден. */
    private fun employeeName(employeeId: Long): String =
        employees.findById(employeeId).map { it.fullName() }.orElse("")

    private fun ProsecutorCandidateRow.toView() = ProsecutorCandidateView(prosecutorId, fullName, activeCases, maxActiveCases, specializationMatch)
}
