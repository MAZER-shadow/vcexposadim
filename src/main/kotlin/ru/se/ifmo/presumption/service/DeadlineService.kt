package ru.se.ifmo.presumption.service

import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import ru.se.ifmo.presumption.domain.entity.CaseDeadline
import ru.se.ifmo.presumption.domain.enums.DeadlineStatus
import ru.se.ifmo.presumption.dto.CreateDeadlineRequest
import ru.se.ifmo.presumption.dto.DeadlineView
import ru.se.ifmo.presumption.exception.BusinessRuleException
import ru.se.ifmo.presumption.exception.NotFoundException
import ru.se.ifmo.presumption.repository.CaseDeadlineRepository
import ru.se.ifmo.presumption.security.CurrentEmployee
import ru.se.ifmo.presumption.service.policy.CaseAccessPolicy

/**
 * Контрольные сроки дел (FR-06).
 *
 * Сотрудник задаёт сроки; напоминания и отметка просрочки выполняются процедурой
 * этапа 2 `pr_generate_deadline_notifications` по расписанию. Здесь — управление сроками.
 */
@Service
class DeadlineService(
    private val deadlines: CaseDeadlineRepository,
    private val cases: CaseService,
    private val caseMapper: CaseMapper,
    private val access: CaseAccessPolicy,
    private val current: CurrentEmployee,
) {

    /** Сроки дела по возрастанию даты. */
    @Transactional(readOnly = true)
    fun listByCase(caseId: Long): List<DeadlineView> {
        access.requireRead(cases.getEntity(caseId))
        return caseMapper.toDeadlineViews(deadlines.findByCaseIdOrderByDueAtAsc(caseId))
    }

    /** Задаёт новый контрольный срок. */
    @PreAuthorize("hasAnyRole('INVESTIGATOR','ADMIN')")
    @Transactional
    fun create(caseId: Long, request: CreateDeadlineRequest): DeadlineView {
        access.requireEdit(cases.getEntity(caseId))
        val saved = deadlines.saveAndFlush(
            CaseDeadline().also {
                it.caseId = caseId
                it.deadlineType = request.deadlineType.trim()
                it.dueAt = request.dueAt
                it.description = request.description.trim()
                it.status = DeadlineStatus.OPEN
                it.createdBy = current.requireId()
            },
        )
        return caseMapper.toDeadlineViews(listOf(saved)).first()
    }

    /** Закрывает срок как исполненный — предупреждение по нему больше не приходит (UC-7). */
    @PreAuthorize("hasAnyRole('INVESTIGATOR','PROSECUTOR','PROSECUTOR_HEAD','ADMIN')")
    @Transactional
    fun complete(deadlineId: Long): DeadlineView = close(deadlineId, DeadlineStatus.COMPLETED)

    /** Отменяет срок. */
    @PreAuthorize("hasAnyRole('INVESTIGATOR','ADMIN')")
    @Transactional
    fun cancel(deadlineId: Long): DeadlineView = close(deadlineId, DeadlineStatus.CANCELLED)

    private fun close(deadlineId: Long, target: DeadlineStatus): DeadlineView {
        val deadline = deadlines.findById(deadlineId).orElse(null) ?: throw NotFoundException("Срок не найден")
        access.requireRead(cases.getEntity(deadline.caseId))
        if (deadline.status == DeadlineStatus.COMPLETED || deadline.status == DeadlineStatus.CANCELLED) {
            throw BusinessRuleException("Срок уже закрыт")
        }
        deadline.status = target
        return caseMapper.toDeadlineViews(listOf(deadlines.saveAndFlush(deadline))).first()
    }
}
