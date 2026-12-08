package ru.se.ifmo.presumption.dto

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Size
import java.time.Instant

/** Запрос планирования заседания (FR-16). */
data class PlanHearingRequest(
    val caseId: Long,
    @field:NotNull @field:Schema(description = "Судья заседания") val judgeId: Long,
    @field:NotNull @field:Schema(description = "Зал") val courtroomId: Long,
    @field:Schema(description = "Начало", example = "2026-12-10T10:00:00Z") val startsAt: Instant,
    @field:Schema(description = "Окончание") val endsAt: Instant,
)

/** Запрос переноса заседания. */
data class RescheduleHearingRequest(
    @field:Schema(description = "Новое начало") val startsAt: Instant,
    @field:Schema(description = "Новое окончание") val endsAt: Instant,
    @field:Schema(description = "Новый зал; если не задан, остаётся прежним") val courtroomId: Long? = null,
    @field:Size(max = 1000) @field:Schema(description = "Причина переноса") val reason: String? = null,
)

/** Запрос отмены заседания. */
data class CancelHearingRequest(
    @field:Size(max = 1000) @field:Schema(description = "Причина отмены") val reason: String? = null,
)

/** Фильтр календаря заседаний (FR-15). */
data class HearingFilter(
    @field:Schema(description = "Идентификатор судьи") val judgeId: Long? = null,
    @field:Schema(description = "Идентификатор зала") val courtroomId: Long? = null,
    @field:Schema(description = "Идентификатор дела") val caseId: Long? = null,
    @field:Schema(description = "Состояние заседания: scheduled, confirmed, completed, postponed, cancelled") val status: String? = null,
    @field:Schema(description = "Начало периода") val from: Instant? = null,
    @field:Schema(description = "Конец периода") val to: Instant? = null,
    @field:Schema(description = "Номер страницы, начиная с 0", defaultValue = "0") val page: Int = 0,
    @field:Schema(description = "Размер страницы, 1…100", defaultValue = "20") val size: Int = 20,
) {
    /** Параметры разбиения страницы. */
    fun paging(): PageRequest = PageRequest(page, size)
}

/** Запрос фиксации явки участника (FR-17). */
data class AttendanceRequest(
    @field:NotBlank @field:Schema(description = "Статус: confirmed, declined, present или absent", example = "confirmed") val status: String,
)

/** Запрос фиксации результата заседания (FR-18). */
data class HearingResultRequest(
    @field:NotBlank @field:Size(max = 4000) @field:Schema(description = "Краткий итог заседания") val summary: String,
)

/** Участник заседания и его явка. */
data class HearingParticipantView(
    val personId: Long,
    val fullName: String,
    @field:Schema(description = "Статус явки: pending, confirmed, declined, present, absent") val attendanceStatus: String,
    val responseAt: Instant?,
    val responseRegisteredByName: String?,
)

/** Документ заседания. */
data class HearingDocumentView(
    val id: Long,
    val originalName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val uploadedAt: Instant,
    val uploadedByName: String?,
)

/** Заседание. */
data class HearingView(
    val id: Long,
    val caseId: Long,
    val caseNumber: String,
    val judgeId: Long,
    val judgeName: String,
    val courtroomId: Long,
    val courtroomName: String,
    val startsAt: Instant,
    val endsAt: Instant,
    @field:Schema(description = "Статус: scheduled, confirmed, postponed, cancelled, completed") val status: String,
    @field:Schema(description = "Итог заседания; заполняется после проведения") val resultSummary: String?,
    val createdByName: String?,
    val participants: List<HearingParticipantView>,
    val documents: List<HearingDocumentView>,
)
