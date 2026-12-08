package ru.se.ifmo.presumption.service

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.security.authentication.AuthenticationManager
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.AuthenticationException
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.stereotype.Service
import ru.se.ifmo.presumption.dto.EmployeeView
import ru.se.ifmo.presumption.dto.LoginRequest
import ru.se.ifmo.presumption.exception.UnauthenticatedException
import ru.se.ifmo.presumption.security.EmployeePrincipal
import ru.se.ifmo.presumption.security.EmployeeSessionContextRepository

/**
 * Вход и выход (FR-01).
 *
 * Пользователь входит по логину и паролю; после проверки создаётся сессия с правами его роли.
 * При неверном пароле сессия не создаётся, блокированная учётная запись не входит.
 */
@Service
class AuthService(
    private val authenticationManager: AuthenticationManager,
    private val sessions: EmployeeSessionContextRepository,
    private val accounts: AccountService,
) {

    /** Проверяет логин и пароль и открывает сессию. */
    fun login(request: LoginRequest, httpRequest: HttpServletRequest, httpResponse: HttpServletResponse): EmployeeView {
        val authentication = try {
            authenticationManager.authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated(request.login.trim(), request.password),
            )
        } catch (e: AuthenticationException) {
            throw UnauthenticatedException("Неверный логин или пароль")
        }

        val principal = authentication.principal as? EmployeePrincipal ?: throw UnauthenticatedException()
        val context = SecurityContextHolder.createEmptyContext()
        context.authentication = authentication

        sessions.saveContext(context, httpRequest, httpResponse)
        SecurityContextHolder.setContext(context)

        return accounts.me()
    }

    /** Закрывает сессию текущего сотрудника. */
    fun logout(httpRequest: HttpServletRequest) {
        sessions.logout(httpRequest)
    }

    /** Сотрудник текущей сессии. */
    fun me(): EmployeeView = accounts.me()
}
