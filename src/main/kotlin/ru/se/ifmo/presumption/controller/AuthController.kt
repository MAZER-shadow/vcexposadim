package ru.se.ifmo.presumption.controller

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import ru.se.ifmo.presumption.dto.ChangePasswordRequest
import ru.se.ifmo.presumption.dto.EmployeeView
import ru.se.ifmo.presumption.dto.LoginRequest
import ru.se.ifmo.presumption.service.AccountService
import ru.se.ifmo.presumption.service.AuthService

/** Вход и выход (FR-01). */
@Tag(name = "Вход", description = "Вход по логину и паролю, сессия и смена собственного пароля")
@RestController
@RequestMapping("/api/auth")
class AuthController(
    private val auth: AuthService,
    private val accounts: AccountService,
) {

    /** Открывает сессию; при неверном пароле или заблокированной учётной записи возвращает 401. */
    @Operation(summary = "Войти", description = "После входа сессия действует для всех запросов, в том числе из Swagger UI")
    @PostMapping("/login")
    fun login(
        @Valid @RequestBody request: LoginRequest,
        httpRequest: HttpServletRequest,
        httpResponse: HttpServletResponse,
    ): EmployeeView = auth.login(request, httpRequest, httpResponse)

    /** Закрывает сессию текущего сотрудника. */
    @Operation(summary = "Выйти")
    @PostMapping("/logout")
    fun logout(httpRequest: HttpServletRequest) = auth.logout(httpRequest)

    /** Сотрудник текущей сессии с его ролями. */
    @Operation(summary = "Текущий сотрудник", description = "Роли читаются из базы при каждом запросе")
    @GetMapping("/me")
    fun me(): EmployeeView = auth.me()

    /** Меняет пароль текущего сотрудника. */
    @Operation(summary = "Сменить свой пароль")
    @PostMapping("/password")
    fun changePassword(@Valid @RequestBody request: ChangePasswordRequest) = accounts.changePassword(request)
}
