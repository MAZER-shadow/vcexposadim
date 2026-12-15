package ru.se.ifmo.presumption.service

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.slf4j.LoggerFactory
import org.springframework.dao.DataAccessException
import org.springframework.security.authentication.AuthenticationManager
import org.springframework.security.authentication.InternalAuthenticationServiceException
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.AuthenticationException
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.stereotype.Service
import ru.se.ifmo.presumption.dbfn.DbErrorTranslator
import ru.se.ifmo.presumption.dto.EmployeeView
import ru.se.ifmo.presumption.dto.LoginRequest
import ru.se.ifmo.presumption.exception.ServiceUnavailableException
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
    private val dbErrors: DbErrorTranslator,
) {

    private val log = LoggerFactory.getLogger(javaClass)

    /**
     * Проверяет логин и пароль и открывает сессию.
     *
     * Если база недоступна, учётную запись прочитать нельзя — это не ошибка пароля: клиент получает 503,
     * а причина остаётся в журнале. Внутренние ошибки проверки разбирает `failedLogin`.
     */
    fun login(request: LoginRequest, httpRequest: HttpServletRequest, httpResponse: HttpServletResponse): EmployeeView {
        val authentication = try {
            authenticationManager.authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated(request.login.trim(), request.password),
            )
        } catch (e: InternalAuthenticationServiceException) {
            throw failedLogin(e)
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

    /**
     * Разбирает внутреннюю ошибку проверки входа.
     *
     * Spring Security упаковывает в `InternalAuthenticationServiceException` и отказ базы,
     * и отказ самой учётной записи — например, блокировку. Их нужно различать: база — это 503
     * с записью причины в журнале; блокировка — как неверный пароль, 401; непредвиденная ошибка —
     * 500 с идентификатором, а не «неверный пароль».
     */
    private fun failedLogin(e: InternalAuthenticationServiceException): RuntimeException {
        val failure = generateSequence(e.cause) { it.cause }.filterIsInstance<DataAccessException>().firstOrNull()
        val noDatabase = e.cause is ServiceUnavailableException || (failure != null && dbErrors.isConnectionFailure(failure))
        if (noDatabase) {
            // одна строка без трассировки: причина у всех попыток одна, как и у фильтра DatabaseFailureFilter
            val rootCause = generateSequence<Throwable>(e) { it.cause }.last()
            log.error("Вход не выполнен: база данных недоступна — причина: {}", rootCause.toString())
            return ServiceUnavailableException()
        }
        return when (val cause = e.cause) {
            is AuthenticationException -> UnauthenticatedException("Неверный логин или пароль")
            else -> IllegalStateException("Проверка входа завершилась непредвиденной ошибкой", cause)
        }
    }

    /** Закрывает сессию текущего сотрудника. */
    fun logout(httpRequest: HttpServletRequest) {
        sessions.logout(httpRequest)
    }

    /** Сотрудник текущей сессии. */
    fun me(): EmployeeView = accounts.me()
}
