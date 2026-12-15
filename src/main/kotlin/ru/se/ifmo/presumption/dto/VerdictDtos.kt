package ru.se.ifmo.presumption.dto

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.PastOrPresent
import jakarta.validation.constraints.Size
import java.time.Instant
import java.time.LocalDate

/** Запрос регистрации итогового приговора (FR-19). Судья — всегда текущий сотрудник. */
data class RegisterVerdictRequest(
    @field:NotNull @field:PastOrPresent @field:Schema(description = "Дата приговора, не в будущем", example = "2026-12-01") val verdictDate: LocalDate,
    @field:NotBlank @field:Schema(description = "Результат: conviction, acquittal или dismissal", example = "acquittal") val outcome: String,
    @field:NotBlank @field:Size(max = 4000) @field:Schema(description = "Описательная часть") val summary: String,
    @field:Size(max = 1000) @field:Schema(description = "Назначенное наказание; обязательно для conviction") val penaltyDescription: String? = null,
    @field:Min(0) @field:Max(6000) @field:Schema(description = "Срок лишения свободы в месяцах", example = "24") val imprisonmentMonths: Int? = null,
    @field:Schema(description = "Дата вступления в силу") val effectiveDate: LocalDate? = null,
)

/** Приговор. */
data class VerdictView(
    val id: Long,
    val caseId: Long,
    val caseNumber: String,
    val judgeId: Long,
    val judgeName: String,
    val verdictDate: LocalDate,
    @field:Schema(description = "conviction, acquittal или dismissal") val outcome: String,
    val penaltyDescription: String?,
    val imprisonmentMonths: Int?,
    val summary: String,
    @field:Schema(description = "Итоговый приговор") val final: Boolean,
    val effectiveDate: LocalDate?,
    @field:Schema(description = "Документ приговора приложен") val documentAttached: Boolean,
)

/** Архивная карточка дела. Создаётся функцией этапа 2 `fn_record_verdict` вместе с итоговым приговором. */
data class ArchiveRecordView(
    val id: Long,
    val caseId: Long,
    val caseNumber: String,
    val verdictId: Long,
    @field:Schema(description = "Архивный номер", example = "ARC-2026-000042") val archiveNumber: String,
    val archivedAt: Instant,
    val archivedByEmployeeId: Long,
    val archivedByEmployeeName: String?,
    val annotation: String?,
)

/** Фильтр поиска по архиву (FR-20). Все параметры необязательные и комбинируются; результат — постранично. */
data class ArchiveSearchRequest(
    @field:Schema(description = "Статья УК", example = "158.1") val articleCode: String? = null,
    @field:Schema(description = "Идентификатор судьи") val judgeId: Long? = null,
    @field:Schema(description = "Результат: conviction, acquittal, dismissal", example = "acquittal") val outcome: String? = null,
    @field:Schema(description = "Год приговора", example = "2026") val year: Int? = null,
    @field:Schema(description = "Минимальный срок наказания в месяцах") val minMonths: Int? = null,
    @field:Schema(description = "Максимальный срок наказания в месяцах") val maxMonths: Int? = null,
    @field:Schema(description = "Номер страницы, начиная с 0", defaultValue = "0") val page: Int = 0,
    @field:Schema(description = "Размер страницы, 1…100", defaultValue = "20") val size: Int = 20,
) {
    /** Параметры разбиения страницы. */
    fun paging(): PageRequest = PageRequest(page, size)
}

/** Строка результата поиска по архиву. */
data class ArchiveRowView(
    @field:Schema(description = "Идентификатор дела; по нему открывается карточка") val caseId: Long,
    val archiveNumber: String,
    val caseNumber: String,
    val articleCode: String,
    val verdictDate: LocalDate,
    val outcome: String,
    val imprisonmentMonths: Int?,
    val judgeName: String,
)

/** Показатели одного судьи за период (FR-21). */
data class JudgeStatisticsView(
    val judgeId: Long,
    val judgeName: String,
    @field:Schema(description = "Число приговоров за период") val cases: Int,
    val convictions: Int,
    val acquittals: Int,
    val dismissals: Int,
    @field:Schema(description = "Доля обвинительных приговоров, 0…1; null, если дел нет") val convictionShare: Double?,
    val acquittalShare: Double?,
    val dismissalShare: Double?,
    @field:Schema(description = "Средний срок наказания в месяцах; только по приговорам с назначенным сроком") val averageImprisonmentMonths: Double?,
)

/** Статистика по судьям за период. */
data class StatisticsView(
    val from: LocalDate,
    val to: LocalDate,
    @field:Schema(description = "Число приговоров за период") val totalCases: Int,
    val judges: List<JudgeStatisticsView>,
)
