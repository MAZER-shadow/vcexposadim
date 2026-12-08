package ru.se.ifmo.presumption.dto

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Size
import java.time.Instant

/** Запрос изменения профиля прокурора (FR-12). */
data class UpdateProsecutorProfileRequest(
    @field:Min(1) @field:Schema(description = "Сколько дел прокурор может вести одновременно", example = "5") val maxActiveCases: Int = 10,
    @field:Schema(description = "Доступен для новых назначений") val available: Boolean = true,
    @field:Size(max = 1000) @field:Schema(description = "Заметка о специализации") val specializationNote: String? = null,
    @field:Schema(description = "Коды категорий дел, по которым специализируется прокурор", example = "[\"THEFT\", \"FRAUD\"]") val categoryCodes: List<String> = emptyList(),
)

/** Кандидат на назначение — строка результата `fn_recommend_prosecutor`. */
data class ProsecutorCandidateView(
    val prosecutorId: Long,
    val fullName: String,
    @field:Schema(description = "Число активных дел без учёта текущего") val activeCases: Long,
    val maxActiveCases: Int,
    @field:Schema(description = "Специализация совпадает с категорией дела") val specializationMatch: Boolean,
)

/** Ответ рекомендации: список кандидатов и первый из них. */
data class RecommendationView(
    val caseId: Long,
    @field:Schema(description = "Первый кандидат: нужная специализация и наименьшая нагрузка; null, если кандидатов нет") val recommended: ProsecutorCandidateView?,
    val candidates: List<ProsecutorCandidateView>,
    @field:Schema(description = "Сообщение, когда подходящих кандидатов нет") val message: String?,
)

/** Запрос назначения прокурора (FR-14). */
data class AssignProsecutorRequest(
    @field:NotNull val prosecutorId: Long,
    @field:Size(max = 1000) @field:Schema(description = "Причина; обязательна, если выбран не первый рекомендованный кандидат") val reason: String? = null,
)

/** Назначение прокурора на дело. */
data class AssignmentView(
    val id: Long,
    val caseId: Long,
    val prosecutorId: Long,
    val prosecutorName: String,
    val assignedByEmployeeId: Long,
    val assignedByName: String,
    val assignedAt: Instant,
    @field:Schema(description = "Когда назначение закрыто; null — назначение действует") val endedAt: Instant?,
    val reason: String?,
)

/** Профиль прокурора. */
data class ProsecutorProfileView(
    val employeeId: Long,
    val fullName: String,
    val maxActiveCases: Int,
    val available: Boolean,
    val specializationNote: String?,
    @field:Schema(description = "Категории специализации") val categories: List<CodeNameView>,
    @field:Schema(description = "Число действующих назначений") val activeAssignments: Long,
    val active: Boolean,
)
