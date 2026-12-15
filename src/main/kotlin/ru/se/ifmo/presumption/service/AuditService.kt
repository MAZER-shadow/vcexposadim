package ru.se.ifmo.presumption.service

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import ru.se.ifmo.presumption.domain.entity.AuditLogEntry
import ru.se.ifmo.presumption.domain.enums.RoleCode
import ru.se.ifmo.presumption.dto.AuditEntryView
import ru.se.ifmo.presumption.dto.AuditFilter
import ru.se.ifmo.presumption.dto.PageRequest
import ru.se.ifmo.presumption.dto.PageResponse
import ru.se.ifmo.presumption.exception.ForbiddenException
import ru.se.ifmo.presumption.repository.AuditLogRepository
import ru.se.ifmo.presumption.security.CurrentEmployee

/**
 * Журнал аудита (FR-22, UC-7). Записи создают триггеры этапа 2; приложение только читает.
 *
 * Администратор видит весь журнал. Остальные — только собственные действия, в том числе
 * историю изменений объекта, к которому у них есть доступ.
 */
@Service
class AuditService(
    private val audit: AuditLogRepository,
    private val dictionary: DictionaryService,
    private val current: CurrentEmployee,
) {

    /** Журнал с фильтрами: по объекту и по сотруднику. */
    @Transactional(readOnly = true)
    fun list(filter: AuditFilter): PageResponse<AuditEntryView> {
        val isAdmin = current.hasAnyRole(RoleCode.ADMIN.code)
        if (!isAdmin && filter.employeeId != null && filter.employeeId != current.requireId()) {
            throw ForbiddenException("Доступна только история собственных действий")
        }

        val me = current.requireId()
        val page = when {
            filter.entityName != null && filter.entityId != null ->
                // чужие действия с объектом отсекает сам запрос: иначе страница выходила с пропусками, а счётчик — чужой
                if (isAdmin) {
                    audit.findByEntityNameAndEntityIdOrderByCreatedAtDescAuditIdDesc(filter.entityName.trim(), filter.entityId, filter.paging().toPageable())
                } else {
                    audit.findByEntityNameAndEntityIdAndEmployeeIdOrderByCreatedAtDescAuditIdDesc(
                        filter.entityName.trim(),
                        filter.entityId,
                        me,
                        filter.paging().toPageable(),
                    )
                }
            filter.employeeId != null -> audit.findByEmployeeIdOrderByCreatedAtDescAuditIdDesc(filter.employeeId, filter.paging().toPageable())
            isAdmin -> audit.findAllByOrderByCreatedAtDescAuditIdDesc(filter.paging().toPageable())
            else -> audit.findByEmployeeIdOrderByCreatedAtDescAuditIdDesc(me, filter.paging().toPageable())
        }

        // каждый запрос сотрудника без прав администратора уже отобран по нему самому
        return PageResponse(toViews(page.content), page.number, page.size, page.totalElements, page.totalPages)
    }

    /** История одного объекта: например, смен статуса допуска доказательства (FR-09); постранично. */
    @Transactional(readOnly = true)
    fun objectHistory(entityName: String, entityId: Long, paging: PageRequest): PageResponse<AuditEntryView> =
        list(AuditFilter(entityName = entityName, entityId = entityId, page = paging.page, size = paging.size))

    private fun toViews(entries: List<AuditLogEntry>): List<AuditEntryView> {
        val names = dictionary.employeeNames(entries.mapNotNull { it.employeeId })
        return entries.map { e ->
            AuditEntryView(
                id = e.auditId!!,
                employeeId = e.employeeId,
                employeeName = names[e.employeeId],
                entityName = e.entityName,
                entityId = e.entityId,
                actionCode = e.actionCode,
                oldData = e.oldData,
                newData = e.newData,
                createdAt = e.createdAt,
            )
        }
    }
}
