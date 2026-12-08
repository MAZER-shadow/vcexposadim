package ru.se.ifmo.presumption.dto

import io.swagger.v3.oas.annotations.media.Schema
import java.time.Instant

/** Фильтр журнала аудита. */
data class AuditFilter(
    @field:Schema(description = "Имя таблицы: criminal_cases, evidences, hearings, prosecutor_assignments, verdicts, archive_records") val entityName: String? = null,
    @field:Schema(description = "Идентификатор объекта") val entityId: Long? = null,
    @field:Schema(description = "Идентификатор сотрудника") val employeeId: Long? = null,
    @field:Schema(description = "Номер страницы, начиная с 0", defaultValue = "0") val page: Int = 0,
    @field:Schema(description = "Размер страницы, 1…100", defaultValue = "20") val size: Int = 20,
) {
    /** Параметры разбиения страницы. */
    fun paging(): PageRequest = PageRequest(page, size)
}

/** Запись журнала аудита (FR-22). */
data class AuditEntryView(
    val id: Long,
    @field:Schema(description = "Кто выполнил операцию; null, если запись создана системой или напрямую через SQL") val employeeId: Long?,
    val employeeName: String?,
    val entityName: String,
    val entityId: Long?,
    @field:Schema(description = "INSERT, UPDATE или DELETE") val actionCode: String,
    @field:Schema(description = "Объект до изменения в JSON") val oldData: String?,
    @field:Schema(description = "Объект после изменения в JSON") val newData: String?,
    val createdAt: Instant,
)
