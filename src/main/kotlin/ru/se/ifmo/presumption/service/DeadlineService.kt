package ru.se.ifmo.presumption.service

import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import ru.se.ifmo.presumption.domain.entity.CaseDeadline
import ru.se.ifmo.presumption.domain.enums.DeadlineStatus
import ru.se.ifmo.presumption.dto.CreateDeadlineRequest
import ru.se.ifmo.presumption.dto.DeadlineView
import ru.se.ifmo.presumption.dto.PageRequest
import ru.se.ifmo.presumption.dto.PageResponse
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

    /** Страница сроков дела по возрастанию даты — вкладка карточки дела. */
    @Transactional(readOnly = true)
    fun listByCase(caseId: Long, paging: PageRequest): PageResponse<DeadlineView> {
        access.requireRead(cases.getEntity(caseId))
        val page = deadlines.findByCaseIdOrderByDueAtAscDeadlineIdAsc(caseId, paging.toPageable())
        return PageResponse(caseMapper.toDeadlineViews(page.content), page.number, page.size, page.totalElements, page.totalPages)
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
