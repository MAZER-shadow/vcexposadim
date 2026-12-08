package ru.se.ifmo.presumption.service

import org.springframework.stereotype.Component
import ru.se.ifmo.presumption.domain.entity.CasePerson
import ru.se.ifmo.presumption.domain.entity.CaseStatusHistory
import ru.se.ifmo.presumption.domain.entity.CaseDeadline
import ru.se.ifmo.presumption.domain.entity.CriminalCase
import ru.se.ifmo.presumption.domain.entity.Person
import ru.se.ifmo.presumption.domain.entity.ProsecutorAssignment
import ru.se.ifmo.presumption.dto.AssignmentView
import ru.se.ifmo.presumption.dto.CasePersonView
import ru.se.ifmo.presumption.dto.CaseView
import ru.se.ifmo.presumption.dto.DeadlineView
import ru.se.ifmo.presumption.dto.StatusChangeView
import ru.se.ifmo.presumption.repository.CaseCategoryRepository
import ru.se.ifmo.presumption.repository.CaseStatusRepository
import ru.se.ifmo.presumption.repository.ProceduralRoleRepository
import ru.se.ifmo.presumption.repository.ProsecutorAssignmentRepository
import java.time.LocalDate

/**
 * Строит представления дел и того, что к ним относится: участники, сроки, история статусов.
 *
 * Имена для справочных полей загружаются пачкой, чтобы карточка и список дел
 * не порождали по запросу на каждую строку.
 */
@Component
class CaseMapper(
    private val statuses: CaseStatusRepository,
    private val categories: CaseCategoryRepository,
    private val proceduralRoles: ProceduralRoleRepository,
    private val assignments: ProsecutorAssignmentRepository,
    private val dictionary: DictionaryService,
) {

    /** Список дел с названиями статуса, категории, следователя и прокурора. */
    fun toCaseViews(entities: List<CriminalCase>): List<CaseView> {
        if (entities.isEmpty()) return emptyList()

        val statusById = statuses.findAllById(entities.map { it.statusId }).associateBy { it.statusId }
        val categoryById = categories.findAllById(entities.map { it.categoryId }).associateBy { it.categoryId }
        val caseIds = entities.mapNotNull { it.caseId }
        val activeAssignments = assignments.findByCaseIdInAndEndedAtIsNull(caseIds).associateBy { it.caseId }
        val prosecutorIds = activeAssignments.values.map { it.prosecutorId }
        val names = dictionary.employeeNames(entities.map { it.investigatorId } + prosecutorIds)
        val departments = entities.map { it.departmentId }.distinct().associateWith { dictionary.departmentName(it) }

        return entities.map { entity ->
            val status = statusById[entity.statusId]
            val category = categoryById[entity.categoryId]
            val assignment = activeAssignments[entity.caseId]
            CaseView(
                id = entity.caseId!!,
                caseNumber = entity.caseNumber,
                registrationDate = entity.registrationDate,
                articleCode = entity.articleCode,
                categoryCode = category?.code ?: "",
                categoryName = category?.name ?: "",
                statusCode = status?.code ?: "",
                statusName = status?.name ?: "",
                investigatorId = entity.investigatorId,
                investigatorName = names[entity.investigatorId] ?: "",
                departmentId = entity.departmentId,
                departmentName = departments[entity.departmentId],
                prosecutorId = assignment?.prosecutorId,
                prosecutorName = assignment?.let { names[it.prosecutorId] },
                investigationDeadline = entity.investigationDeadline,
                limitationDate = entity.limitationDate,
                shortDescription = entity.shortDescription,
                createdAt = entity.createdAt,
                updatedAt = entity.updatedAt,
            )
        }
    }

    /** Одно дело; используется там, где нужно получить представление после изменения. */
    fun toCaseView(entity: CriminalCase): CaseView = toCaseViews(listOf(entity)).first()

    /** Участники дела; роли и имена лиц загружаются пачкой. */
    fun toCasePersonViews(links: List<CasePerson>, persons: Map<Long, Person>): List<CasePersonView> {
        val roleById = proceduralRoles.findAllById(links.map { it.id.proceduralRoleId }).associateBy { it.proceduralRoleId }
        val today = LocalDate.now()
        return links.sortedBy { it.id.personId }.map { link ->
            val person = persons[link.id.personId]
            val role = roleById[link.id.proceduralRoleId]
            val validTo = link.validTo
            CasePersonView(
                personId = link.id.personId,
                lastName = person?.lastName ?: "",
                firstName = person?.firstName ?: "",
                middleName = person?.middleName,
                fullName = person?.fullName() ?: "",
                proceduralRoleCode = role?.code ?: "",
                proceduralRoleName = role?.name ?: "",
                validFrom = link.validFrom,
                validTo = validTo,
                active = validTo == null || !validTo.isBefore(today),
                note = link.note,
            )
        }
    }

    /** История статусов дела. */
    fun toStatusChangeViews(rows: List<CaseStatusHistory>): List<StatusChangeView> {
        if (rows.isEmpty()) return emptyList()
        val statusById = statuses.findAllById(rows.flatMap { listOfNotNull(it.oldStatusId, it.newStatusId) }.distinct())
            .associateBy { it.statusId }
        val names = dictionary.employeeNames(rows.mapNotNull { it.changedBy })
        return rows.map { row ->
            StatusChangeView(
                id = row.historyId!!,
                oldStatusCode = statusById[row.oldStatusId]?.code,
                oldStatusName = statusById[row.oldStatusId]?.name,
                newStatusCode = statusById[row.newStatusId]?.code ?: "",
                newStatusName = statusById[row.newStatusId]?.name ?: "",
                changedByEmployeeId = row.changedBy,
                changedByEmployeeName = names[row.changedBy],
                changedAt = row.changedAt,
                comment = row.comment,
            )
        }
    }

    /** Контрольные сроки дела. */
    fun toDeadlineViews(rows: List<CaseDeadline>): List<DeadlineView> {
        val names = dictionary.employeeNames(rows.map { it.createdBy })
        return rows.map { row ->
            DeadlineView(
                id = row.deadlineId!!,
                caseId = row.caseId,
                deadlineType = row.deadlineType,
                dueAt = row.dueAt,
                description = row.description,
                status = row.status.code,
                createdByName = names[row.createdBy],
            )
        }
    }

    /** Назначение прокурора. */
    fun toAssignmentViews(rows: List<ProsecutorAssignment>): List<AssignmentView> {
        if (rows.isEmpty()) return emptyList()
        val names = dictionary.employeeNames(rows.flatMap { listOf(it.prosecutorId, it.assignedBy) })
        return rows.map { row ->
            AssignmentView(
                id = row.assignmentId!!,
                caseId = row.caseId,
                prosecutorId = row.prosecutorId,
                prosecutorName = names[row.prosecutorId] ?: "",
                assignedByEmployeeId = row.assignedBy,
                assignedByName = names[row.assignedBy] ?: "",
                assignedAt = row.assignedAt,
                endedAt = row.endedAt,
                reason = row.reason,
            )
        }
    }

    /** Одно назначение. */
    fun toAssignmentView(row: ProsecutorAssignment): AssignmentView = toAssignmentViews(listOf(row)).first()
}
