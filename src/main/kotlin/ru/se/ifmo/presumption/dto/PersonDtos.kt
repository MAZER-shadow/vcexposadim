package ru.se.ifmo.presumption.dto

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.PastOrPresent
import jakarta.validation.constraints.Size
import java.time.Instant
import java.time.LocalDate

/** Запрос создания физического лица. */
data class CreatePersonRequest(
    @field:NotBlank @field:Size(max = 80) @field:Schema(description = "Фамилия") val lastName: String,
    @field:NotBlank @field:Size(max = 80) @field:Schema(description = "Имя") val firstName: String,
    @field:Size(max = 80) @field:Schema(description = "Отчество") val middleName: String? = null,
    @field:PastOrPresent @field:Schema(description = "Дата рождения", example = "1990-05-14") val birthDate: LocalDate? = null,
    @field:Size(max = 160) @field:Schema(description = "Электронная почта") val email: String? = null,
    @field:Size(max = 30) @field:Schema(description = "Телефон") val phone: String? = null,
)

/** Запрос изменения данных лица. */
data class UpdatePersonRequest(
    @field:NotBlank @field:Size(max = 80) val lastName: String,
    @field:NotBlank @field:Size(max = 80) val firstName: String,
    @field:Size(max = 80) val middleName: String? = null,
    @field:PastOrPresent val birthDate: LocalDate? = null,
    @field:Size(max = 160) val email: String? = null,
    @field:Size(max = 30) val phone: String? = null,
)

/** Физическое лицо. */
data class PersonView(
    val id: Long,
    val lastName: String,
    val firstName: String,
    val middleName: String?,
    val fullName: String,
    val birthDate: LocalDate?,
    val email: String?,
    val phone: String?,
    @field:Schema(description = "В скольких делах лицо участвует") val caseCount: Long,
)

/**
 * Строка представления `v_person_case_status`: роль лица в деле и итог суда.
 * Процессуальная роль и результат приговора разделены, признака «виновен» нет (FR-23).
 */
data class PersonCaseStatusView(
    val caseId: Long,
    val caseNumber: String,
    @field:Schema(description = "Код процессуальной роли в этом деле", example = "suspect") val proceduralRoleCode: String,
    @field:Schema(description = "Название роли по-русски", example = "Подозреваемый") val proceduralRole: String,
    @field:Schema(description = "Итог суда по делу или null, если приговора ещё нет", example = "acquittal") val courtOutcome: String?,
    val verdictDate: LocalDate?,
)

/** Запрос создания контрольного срока (FR-06). */
data class CreateDeadlineRequest(
    @field:NotBlank @field:Size(max = 40) @field:Schema(description = "Тип срока", example = "investigation") val deadlineType: String,
    @field:Schema(description = "Когда срок наступает", example = "2026-12-15T10:00:00Z") val dueAt: Instant,
    @field:NotBlank @field:Size(max = 1000) @field:Schema(description = "Что нужно сделать") val description: String,
)

/** Контрольный срок дела. */
data class DeadlineView(
    val id: Long,
    val caseId: Long,
    val deadlineType: String,
    val dueAt: Instant,
    val description: String,
    @field:Schema(description = "open, overdue, completed или cancelled") val status: String,
    val createdByName: String?,
)
