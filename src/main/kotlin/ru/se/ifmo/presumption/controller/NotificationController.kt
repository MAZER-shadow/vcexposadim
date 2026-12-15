package ru.se.ifmo.presumption.controller

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springdoc.core.annotations.ParameterObject
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter
import ru.se.ifmo.presumption.dto.AuditEntryView
import ru.se.ifmo.presumption.dto.AuditFilter
import ru.se.ifmo.presumption.dto.PageRequest
import ru.se.ifmo.presumption.dto.PageResponse
import ru.se.ifmo.presumption.realtime.SseEmitterRegistry
import ru.se.ifmo.presumption.security.CurrentEmployee
import ru.se.ifmo.presumption.service.AuditService
import ru.se.ifmo.presumption.service.NotificationService

/** Уведомления текущего сотрудника и поток событий («Приложение Б» отчёта этапа 1). */
@Tag(name = "Уведомления", description = "Уведомления о заседаниях, о сроках и хранении доказательств; поток SSE")
@RestController
@RequestMapping("/api")
class NotificationController(
    private val notifications: NotificationService,
    private val registry: SseEmitterRegistry,
    private val current: CurrentEmployee,
) {

    /** Уведомления о заседаниях; постранично, можно только непрочитанные. */
    @Operation(summary = "Уведомления о заседаниях", description = "Постранично; с непрочитанными: unread=true")
    @GetMapping("/notifications")
    fun notifications(@RequestParam(defaultValue = "false") unread: Boolean, @ParameterObject paging: PageRequest) =
        notifications.myNotifications(unread, paging)

    /** Отмечает уведомление о заседании прочитанным. */
    @Operation(summary = "Прочитать уведомление")
    @PatchMapping("/notifications/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun readNotification(@PathVariable id: Long) = notifications.markNotificationRead(id)

    /** Поток событий: сервер отправляет идентификатор нового уведомления, клиент перечитывает список. */
    @Operation(summary = "Поток событий SSE", description = "text/event-stream; после переподключения список читается заново через /api/notifications?unread=true")
    @GetMapping("/notifications/stream", produces = [MediaType.TEXT_EVENT_STREAM_VALUE])
    fun stream(): SseEmitter = registry.register(current.requireId())

    /** Число непрочитанных уведомлений — для значка в интерфейсе. */
    @Operation(summary = "Число непрочитанных")
    @GetMapping("/notifications/unread-count")
    fun unreadCount(): Map<String, Long> = mapOf("count" to notifications.unreadCount())

    /** Уведомления о сроках и хранении доказательств; постранично, можно только непрочитанные. */
    @Operation(summary = "Уведомления о сроках и хранении", description = "Постранично; с непрочитанными: unread=true")
    @GetMapping("/alerts")
    fun alerts(@RequestParam(defaultValue = "false") unread: Boolean, @ParameterObject paging: PageRequest) =
        notifications.myAlerts(unread, paging)

    /** Число непрочитанных уведомлений о сроках и хранении — для показателя на рабочем столе. */
    @Operation(summary = "Число непрочитанных уведомлений о сроках и хранении")
    @GetMapping("/alerts/unread-count")
    fun unreadAlertCount(): Map<String, Long> = mapOf("count" to notifications.unreadAlertCount())

    /** Отмечает уведомление о сроке или хранении прочитанным. */
    @Operation(summary = "Прочитать уведомление о сроке")
    @PatchMapping("/alerts/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun readAlert(@PathVariable id: Long) = notifications.markAlertRead(id)
}

/** Журнал аудита (UC-7). */
@Tag(name = "Аудит", description = "Журнал значимых операций; записи нельзя изменить или удалить")
@RestController
@RequestMapping("/api")
class AuditController(private val audit: AuditService) {

    /** Журнал с фильтрами. */
    @Operation(summary = "Журнал аудита (FR-22)", description = "Администратор видит весь журнал, остальные — только свои действия")
    @GetMapping("/audit")
    fun list(@ParameterObject filter: AuditFilter): PageResponse<AuditEntryView> = audit.list(filter)

    /** История объекта: например, доказательства или дела; постранично. */
    @Operation(summary = "История объекта")
    @GetMapping("/audit/object")
    fun objectHistory(
        @RequestParam entityName: String,
        @RequestParam entityId: Long,
        @ParameterObject paging: PageRequest,
    ): PageResponse<AuditEntryView> = audit.objectHistory(entityName, entityId, paging)
}
