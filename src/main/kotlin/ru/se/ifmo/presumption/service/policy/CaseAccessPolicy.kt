package ru.se.ifmo.presumption.service.policy

import org.springframework.stereotype.Component
import ru.se.ifmo.presumption.domain.entity.CriminalCase
import ru.se.ifmo.presumption.domain.enums.RoleCode
import ru.se.ifmo.presumption.exception.ForbiddenException
import ru.se.ifmo.presumption.repository.CriminalCaseRepository
import ru.se.ifmo.presumption.repository.ProsecutorAssignmentRepository
import ru.se.ifmo.presumption.security.CurrentEmployee

/**
 * Право на объект: кто видит дело и кто может его менять (NFR-03).
 *
 * Проверка роли через `@PreAuthorize` отвечает на вопрос «разрешена ли операция»,
 * а эта политика — на вопрос «разрешена ли она с этим делом».
 */
@Component
class CaseAccessPolicy(
    private val cases: CriminalCaseRepository,
    private val assignments: ProsecutorAssignmentRepository,
    private val current: CurrentEmployee,
) {

    /** Роли, которые видят все дела. */
    private val readersOfAll = setOf(
        RoleCode.ADMIN.code, RoleCode.JUDGE.code, RoleCode.COURT_CLERK.code,
        RoleCode.PROSECUTOR_HEAD.code, RoleCode.EVIDENCE_OFFICER.code,
    )

    /** Может ли текущий сотрудник читать дело. */
    fun canRead(case: CriminalCase): Boolean {
        val roles = current.roles()
        if (roles.any { it in readersOfAll }) return true
        val me = current.idOrNull() ?: return false
        return when {
            RoleCode.INVESTIGATOR.code in roles -> case.investigatorId == me
            RoleCode.PROSECUTOR.code in roles -> assignments.findByCaseIdAndEndedAtIsNull(caseIdOf(case))?.prosecutorId == me
            else -> false
        }
    }

    /** Проверяет право читать дело; иначе — отказ. */
    fun requireRead(case: CriminalCase) {
        if (!canRead(case)) throw ForbiddenException("Нет доступа к делу ${case.caseNumber}")
    }

    /** Может ли текущий сотрудник менять реквизиты дела. */
    fun canEdit(case: CriminalCase): Boolean {
        val roles = current.roles()
        if (RoleCode.ADMIN.code in roles) return true
        return RoleCode.INVESTIGATOR.code in roles && case.investigatorId == current.idOrNull()
    }

    /** Проверяет право менять реквизиты дела; иначе — отказ. */
    fun requireEdit(case: CriminalCase) {
        if (!canEdit(case)) throw ForbiddenException("Менять дело ${case.caseNumber} может только следователь, который его ведёт, или администратор")
    }

    /** Видит ли текущий сотрудник все дела в реестре. */
    fun seesAllCases(): Boolean = current.roles().any { it in readersOfAll }

    /**
     * Идентификаторы дел, доступные текущему сотруднику, если он видит не всё.
     * `null` — ограничений нет; пустой список — доступных дел нет.
     */
    fun visibleCaseIds(): List<Long>? {
        if (seesAllCases()) return null
        val roles = current.roles()
        val me = current.idOrNull() ?: return emptyList()
        return when {
            RoleCode.INVESTIGATOR.code in roles -> null // ограничение по следователю накладывает сам запрос
            RoleCode.PROSECUTOR.code in roles ->
                assignments.findByProsecutorIdAndEndedAtIsNull(me).mapNotNull { it.caseId.takeIf { id -> id != 0L } }
            else -> emptyList()
        }
    }

    /**
     * Идентификаторы дел, которые текущий сотрудник вправе читать, — для списков,
     * где доступ ограничивают в самом запросе, до разбиения на страницы (поиск по архиву, дела лица).
     * Критерий тот же, что у [canRead]: следователь читает свои дела, прокурор — назначенные ему.
     * `null` — сотрудник видит все дела; пустой список — доступных дел нет.
     */
    fun readableCaseIds(): List<Long>? {
        if (seesAllCases()) return null
        val roles = current.roles()
        val me = current.idOrNull() ?: return emptyList()
        return when {
            RoleCode.INVESTIGATOR.code in roles -> cases.findCaseIdsByInvestigatorId(me)
            RoleCode.PROSECUTOR.code in roles ->
                assignments.findByProsecutorIdAndEndedAtIsNull(me).mapNotNull { it.caseId.takeIf { id -> id != 0L } }
            else -> emptyList()
        }
    }

    private fun caseIdOf(case: CriminalCase): Long = case.caseId ?: 0L
}
