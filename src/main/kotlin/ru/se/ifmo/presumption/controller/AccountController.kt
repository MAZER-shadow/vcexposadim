package ru.se.ifmo.presumption.controller

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.tags.Tag
import org.springdoc.core.annotations.ParameterObject
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import ru.se.ifmo.presumption.dto.BlockAccountRequest
import ru.se.ifmo.presumption.dto.ChangeRolesRequest
import ru.se.ifmo.presumption.dto.CreateAccountRequest
import ru.se.ifmo.presumption.dto.CreateCourtroomRequest
import ru.se.ifmo.presumption.dto.CreateDepartmentRequest
import ru.se.ifmo.presumption.dto.PageRequest
import ru.se.ifmo.presumption.service.AccountService
import ru.se.ifmo.presumption.service.DictionaryService

/** Учётные записи сотрудников (FR-02) и справочник сотрудников для форм. */
@Tag(name = "Учётные записи", description = "Создание и блокировка учётных записей, роли и справочник сотрудников")
@RestController
@RequestMapping("/api")
class AccountController(private val accounts: AccountService) {

    /** Справочник сотрудников для форм: держатель доказательства, судья, прокурор. */
    @Operation(
        summary = "Активные сотрудники",
        description = "Поиск по ФИО и логину и отбор по роли делает сервер; ids — вернуть только сотрудников с этими идентификаторами",
    )
    @GetMapping("/employees")
    fun listEmployees(
        @Parameter(description = "Поиск по ФИО и логину") @RequestParam(required = false) query: String?,
        @Parameter(description = "Код роли, например JUDGE или INVESTIGATOR") @RequestParam(required = false) role: String?,
        @Parameter(description = "Идентификаторы сотрудников через запятую") @RequestParam(required = false) ids: List<Long>?,
        @ParameterObject paging: PageRequest,
    ) = accounts.listActive(paging, query, role, ids)

    /** Сотрудник по идентификатору. */
    @Operation(summary = "Сотрудник по идентификатору")
    @GetMapping("/employees/{id}")
    fun getEmployee(@PathVariable id: Long) = accounts.get(id)

    /** Все учётные записи, включая заблокированных. */
    @Operation(summary = "Все учётные записи (администратор)", description = "Поиск по ФИО и логину; ids — вернуть только сотрудников с этими идентификаторами")
    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/admin/accounts")
    fun listAccounts(
        @Parameter(description = "Поиск по ФИО и логину") @RequestParam(required = false) query: String?,
        @Parameter(description = "Идентификаторы сотрудников через запятую") @RequestParam(required = false) ids: List<Long>?,
        @ParameterObject paging: PageRequest,
    ) = accounts.list(paging, query, ids)

    /** Создаёт учётную запись с ролями. */
    @Operation(summary = "Создать учётную запись (администратор)")
    @PreAuthorize("hasRole('ADMIN')")
    @ResponseStatus(HttpStatus.CREATED)
    @PostMapping("/admin/accounts")
    fun createAccount(@Valid @RequestBody request: CreateAccountRequest) = accounts.create(request)

    /** Блокирует или разблокирует учётную запись. */
    @Operation(summary = "Заблокировать или разблокировать учётную запись (администратор)")
    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/admin/accounts/{id}/block")
    fun blockAccount(@PathVariable id: Long, @Valid @RequestBody request: BlockAccountRequest) =
        accounts.setBlocked(id, request.blocked)

    /** Заменяет роли учётной записи; применяется уже на следующем запросе. */
    @Operation(summary = "Сменить роли учётной записи (администратор)")
    @PreAuthorize("hasRole('ADMIN')")
    @PutMapping("/admin/accounts/{id}/roles")
    fun changeRoles(@PathVariable id: Long, @Valid @RequestBody request: ChangeRolesRequest) =
        accounts.changeRoles(id, request)
}

/** Запрос включения или выключения зала. */
data class ActiveRequest(val active: Boolean)

/** Справочники системы. */
@Tag(name = "Справочники", description = "Роли, статусы, категории, типы доказательств, подразделения и залы")
@RestController
@RequestMapping("/api")
class DictionaryController(private val dictionary: DictionaryService) {

    /** Все справочники одним ответом — для форм интерфейса. */
    @Operation(summary = "Все справочники")
    @GetMapping("/dictionaries")
    fun all() = dictionary.all()

    /** Залы суда: по умолчанию только активные — их предлагают формам; с includeInactive и выключенные. */
    @Operation(summary = "Залы суда", description = "Активные залы; параметр includeInactive=true добавляет выключенные — так администратор находит зал, чтобы включить его снова")
    @GetMapping("/courtrooms")
    fun courtrooms(@Parameter(description = "Показывать и выключенные залы") @RequestParam(defaultValue = "false") includeInactive: Boolean) =
        dictionary.courtrooms(includeInactive)

    /** Добавляет зал. */
    @Operation(summary = "Создать зал (администратор)")
    @PreAuthorize("hasRole('ADMIN')")
    @ResponseStatus(HttpStatus.CREATED)
    @PostMapping("/courtrooms")
    fun createCourtroom(@Valid @RequestBody request: CreateCourtroomRequest) = dictionary.createCourtroom(request)

    /** Включает или выключает зал. */
    @Operation(summary = "Включить или выключить зал (администратор)")
    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/courtrooms/{id}/active")
    fun setCourtroomActive(@PathVariable id: Long, @RequestBody request: ActiveRequest) =
        dictionary.setCourtroomActive(id, request.active)

    /** Добавляет подразделение. */
    @Operation(summary = "Создать подразделение (администратор)")
    @PreAuthorize("hasRole('ADMIN')")
    @ResponseStatus(HttpStatus.CREATED)
    @PostMapping("/departments")
    fun createDepartment(@Valid @RequestBody request: CreateDepartmentRequest) = dictionary.createDepartment(request)
}
