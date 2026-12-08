package ru.se.ifmo.presumption.dto

import io.swagger.v3.oas.annotations.media.Schema
import java.time.Instant

/**
 * Уведомление о заседании сотруднику (`user_notification`, «Приложение Б» отчёта этапа 1).
 * Приходит в реальном времени через SSE и хранится, пока его не прочтут.
 */
data class NotificationView(
    val id: Long,
    val hearingId: Long,
    @field:Schema(description = "HEARING_CREATED, HEARING_RESCHEDULED или HEARING_CANCELLED") val eventType: String,
    val message: String,
    val createdAt: Instant,
    @field:Schema(description = "Прочитано") val read: Boolean,
)

/** Уведомление о сроке дела или о хранении доказательства (`notifications`, этап 2). */
data class AlertView(
    val id: Long,
    @field:Schema(description = "DEADLINE — контрольный срок, EVIDENCE — срок хранения или утеря доказательства, HEARING — заседание") val kind: String,
    val subject: String,
    val body: String,
    val createdAt: Instant,
    @field:Schema(description = "Идентификатор связанного объекта: срока, доказательства или заседания") val relatedId: Long?,
    @field:Schema(description = "Прочитано") val read: Boolean,
)
