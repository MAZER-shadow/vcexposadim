package ru.se.ifmo.presumption.dto

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import java.time.Instant
import java.time.LocalDate

/** Запрос регистрации дела (FR-03). */
data class CreateCaseRequest(
    @field:NotBlank @field:Size(max = 40) @field:Schema(description = "Номер дела, уникален", example = "P-2026-042") val caseNumber: String,
    @field:Schema(description = "Дата регистрации; по умолчанию сегодня", example = "2026-12-01") val registrationDate: LocalDate? = null,
    @field:NotBlank @field:Size(max = 30) @field:Schema(description = "Статья УК", example = "158.1") val articleCode: String,
    @field:NotBlank @field:Schema(description = "Код категории дела", example = "THEFT") val categoryCode: String,
    @field:Schema(description = "Идентификатор подразделения") val departmentId: Long? = null,
    @field:Schema(description = "Следователь; по умолчанию — текущий сотрудник. Задаётся только администратором") val investigatorId: Long? = null,
    @field:Schema(description = "Срок расследования", example = "2027-03-01") val investigationDeadline: LocalDate? = null,
    @field:Schema(description = "Срок давности", example = "2031-12-01") val limitationDate: LocalDate? = null,
    @field:Size(max = 4000) @field:Schema(description = "Краткое описание") val shortDescription: String? = null,
)

/** Запрос изменения реквизитов дела. */
data class UpdateCaseRequest(
    @field:NotBlank @field:Size(max = 30) @field:Schema(description = "Статья УК") val articleCode: String,
    @field:NotBlank @field:Schema(description = "Код категории дела") val categoryCode: String,
    @field:Schema(description = "Срок расследования") val investigationDeadline: LocalDate? = null,
    @field:Schema(description = "Срок давности") val limitationDate: LocalDate? = null,
    @field:Size(max = 4000) @field:Schema(description = "Краткое описание") val shortDescription: String? = null,
)

/** Запрос смены статуса дела (FR-04). */
data class ChangeCaseStatusRequest(
    @field:NotBlank @field:Schema(description = "Новый статус: investigation, transferred_to_court или hearing", example = "investigation") val statusCode: String,
)

/** Фильтр реестра дел. */
data class CaseFilter(
    @field:Schema(description = "Код статуса дела или несколько через запятую: registered, investigation, transferred_to_court, hearing, completed, archived") val statusCode: String? = null,
    @field:Schema(description = "Идентификатор следователя") val investigatorId: Long? = null,
    @field:Schema(description = "Идентификатор категории") val categoryId: Long? = null,
    @field:Schema(description = "Код категории (THEFT, FRAUD, VIOLENCE) — вместо идентификатора", example = "THEFT") val categoryCode: String? = null,
    @field:Schema(description = "Поиск по номеру дела и описанию") val query: String? = null,
    @field:Schema(description = "Идентификаторы дел через запятую — вернуть только эти дела; так страница журнала узнаёт их номера") val ids: List<Long>? = null,
    @field:Schema(description = "Номер страницы, начиная с 0", defaultValue = "0") val page: Int = 0,
    @field:Schema(description = "Размер страницы, 1…100", defaultValue = "20") val size: Int = 20,
) {
    /** Параметры разбиения страницы. */
    fun paging(): PageRequest = PageRequest(page, size)
}

/** Дело в списке и в карточке. */
data class CaseView(
    val id: Long,
    val caseNumber: String,
    val registrationDate: LocalDate,
    val articleCode: String,
    val categoryCode: String,
    val categoryName: String,
    val statusCode: String,
    val statusName: String,
    val investigatorId: Long,
    val investigatorName: String,
    val departmentId: Long,
    val departmentName: String?,
    @field:Schema(description = "Действующий прокурор, если назначен") val prosecutorId: Long?,
    val prosecutorName: String?,
    val investigationDeadline: LocalDate?,
    val limitationDate: LocalDate?,
    val shortDescription: String?,
    val createdAt: Instant,
    val updatedAt: Instant,
)

/** Участник дела с процессуальной ролью (FR-05). */
data class CasePersonView(
    val personId: Long,
    val lastName: String,
    val firstName: String,
    val middleName: String?,
    val fullName: String,
    @field:Schema(description = "Процессуальная роль: suspect, accused, victim, witness, other") val proceduralRoleCode: String,
    val proceduralRoleName: String,
    val validFrom: LocalDate,
    val validTo: LocalDate?,
    @field:Schema(description = "Роль действует сейчас") val active: Boolean,
    val note: String?,
)

/** Запрос связи лица с делом. */
data class LinkPersonRequest(
    val personId: Long,
    @field:NotBlank @field:Schema(description = "Процессуальная роль: suspect, accused, victim, witness, other", example = "witness") val proceduralRoleCode: String,
    @field:Schema(description = "Начало действия роли; по умолчанию сегодня") val validFrom: LocalDate? = null,
    @field:Schema(description = "Конец действия роли") val validTo: LocalDate? = null,
    @field:Size(max = 1000) @field:Schema(description = "Заметка") val note: String? = null,
)

/** Запрос закрытия роли участника: дата, с которой роль перестаёт действовать. */
data class UnlinkPersonRequest(
    @field:NotBlank @field:Schema(description = "Процессуальная роль, которую закрываем") val proceduralRoleCode: String,
    @field:Schema(description = "Дата окончания роли; по умолчанию сегодня") val validTo: LocalDate? = null,
)

/** Запись истории статусов дела — пишется триггером, читается приложением. */
data class StatusChangeView(
    val id: Long,
    val oldStatusCode: String?,
    val oldStatusName: String?,
    val newStatusCode: String,
    val newStatusName: String,
    @field:Schema(description = "Кто изменил статус; пусто, если изменение шло напрямую через SQL") val changedByEmployeeId: Long?,
    val changedByEmployeeName: String?,
    val changedAt: Instant,
    val comment: String?,
)

/**
 * Карточка дела: само дело, назначенный прокурор, история статусов и числа записей для ярлыков вкладок.
 * Участники, сроки, доказательства и заседания не входят в карточку — каждая вкладка грузит свою страницу отдельным адресом.
 */
data class CaseCardView(
    val case: CaseView,
    val prosecutorAssignment: AssignmentView?,
    val statusHistory: List<StatusChangeView>,
    @field:Schema(description = "Числа участников, сроков, доказательств и заседаний — для ярлыков вкладок") val counts: CaseCountsView,
)

/** Числа записей дела по вкладкам. */
data class CaseCountsView(
    val persons: Long,
    val deadlines: Long,
    val evidence: Long,
    val hearings: Long,
)
