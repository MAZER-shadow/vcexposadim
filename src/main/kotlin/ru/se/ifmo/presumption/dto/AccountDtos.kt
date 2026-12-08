package ru.se.ifmo.presumption.dto

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.Email
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotEmpty
import jakarta.validation.constraints.Size

/** Запрос входа: логин и пароль (FR-01). */
data class LoginRequest(
    @field:NotBlank @field:Schema(description = "Логин сотрудника", example = "ivanov") val login: String,
    @field:NotBlank @field:Schema(description = "Пароль") val password: String,
)

/** Запрос смены собственного пароля. */
data class ChangePasswordRequest(
    @field:NotBlank @field:Size(min = 6, max = 100) @field:Schema(description = "Новый пароль, не короче 6 символов") val newPassword: String,
)

/** Запрос создания учётной записи (FR-02). */
data class CreateAccountRequest(
    @field:NotBlank @field:Size(max = 60) @field:Schema(description = "Логин, уникален", example = "smirnov") val login: String,
    @field:NotBlank @field:Size(min = 6, max = 100) @field:Schema(description = "Начальный пароль") val password: String,
    @field:NotBlank @field:Size(max = 80) @field:Schema(description = "Фамилия") val lastName: String,
    @field:NotBlank @field:Size(max = 80) @field:Schema(description = "Имя") val firstName: String,
    @field:Size(max = 80) @field:Schema(description = "Отчество") val middleName: String? = null,
    @field:Email @field:Size(max = 160) @field:Schema(description = "Электронная почта") val email: String? = null,
    @field:Size(max = 30) @field:Schema(description = "Телефон") val phone: String? = null,
    @field:Schema(description = "Идентификатор подразделения") val departmentId: Long? = null,
    @field:NotEmpty @field:Schema(description = "Коды ролей", example = "[\"INVESTIGATOR\"]") val roles: List<String>,
)

/** Запрос смены ролей учётной записи. */
data class ChangeRolesRequest(
    @field:NotEmpty @field:Schema(description = "Новый набор кодов ролей", example = "[\"PROSECUTOR_HEAD\"]") val roles: List<String>,
)

/** Запрос блокировки или разблокировки учётной записи. */
data class BlockAccountRequest(
    @field:Schema(description = "Заблокировать (true) или разблокировать (false)") val blocked: Boolean,
)

/** Учётная запись сотрудника в ответе API — без хеша пароля. */
data class EmployeeView(
    val id: Long,
    val login: String,
    val lastName: String,
    val firstName: String,
    val middleName: String?,
    val fullName: String,
    val email: String?,
    val phone: String?,
    val departmentId: Long?,
    val departmentName: String?,
    @field:Schema(description = "Коды ролей сотрудника") val roles: List<String>,
    @field:Schema(description = "Учётная запись активна") val active: Boolean,
)

/** Запрос создания зала. */
data class CreateCourtroomRequest(
    @field:NotBlank @field:Size(max = 80) @field:Schema(description = "Название зала", example = "Зал № 305") val name: String,
    @field:Size(max = 200) @field:Schema(description = "Расположение") val location: String? = null,
    @field:Schema(description = "Вместимость") @field:Min(1) val capacity: Int = 20,
)

/** Зал суда. */
data class CourtroomView(
    val id: Long,
    val name: String,
    val location: String?,
    val capacity: Int,
    @field:Schema(description = "В зал можно назначать заседания") val active: Boolean,
)

/** Запрос создания подразделения. */
data class CreateDepartmentRequest(
    @field:NotBlank @field:Size(max = 160) @field:Schema(description = "Название подразделения") val name: String,
    @field:NotBlank @field:Schema(description = "Тип: investigation, prosecution, court, evidence, administration", example = "court") val departmentType: String,
)

/** Все справочники одним ответом — для форм интерфейса; у элементов есть идентификаторы строк. */
data class DictionaryView(
    val roles: List<DictionaryItemView>,
    val caseStatuses: List<DictionaryItemView>,
    val caseCategories: List<DictionaryItemView>,
    val proceduralRoles: List<DictionaryItemView>,
    val evidenceTypes: List<DictionaryItemView>,
    val departments: List<ItemView>,
    val courtrooms: List<CourtroomView>,
)
