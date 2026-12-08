package ru.se.ifmo.presumption.security

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.MediaType
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.core.AuthenticationException
import org.springframework.security.web.AuthenticationEntryPoint
import org.springframework.security.web.access.AccessDeniedHandler
import org.springframework.security.web.csrf.CsrfToken
import org.springframework.web.filter.OncePerRequestFilter
import ru.se.ifmo.presumption.exception.ApiException
import ru.se.ifmo.presumption.exception.ForbiddenException
import ru.se.ifmo.presumption.exception.UnauthenticatedException

/** Пишет ошибку входа как JSON, а не как страницу HTML. */
class RestAuthenticationEntryPoint(private val error: ApiException = UnauthenticatedException()) : AuthenticationEntryPoint {

    /** Пишет 401 в JSON, когда запрос без входа. */
    override fun commence(request: HttpServletRequest, response: HttpServletResponse, authException: AuthenticationException) {
        write(response, HttpServletResponse.SC_UNAUTHORIZED, error)
    }
}

/** Пишет отказ в доступе как JSON, а не как страницу HTML. */
class RestAccessDeniedHandler : AccessDeniedHandler {

    /** Пишет 403 в JSON, когда роли или права не хватает. */
    override fun handle(request: HttpServletRequest, response: HttpServletResponse, accessDeniedException: AccessDeniedException) {
        if (response.isCommitted) return
        write(response, HttpServletResponse.SC_FORBIDDEN, ForbiddenException("Недостаточно полномочий для этой операции"))
    }
}

/** Сериализует доменную ошибку в тело ответа. */
internal fun write(response: HttpServletResponse, status: Int, error: ApiException) {
    response.status = status
    response.contentType = MediaType.APPLICATION_JSON_VALUE
    response.characterEncoding = "UTF-8"
    response.writer.write(
        """{"errorCode":"${error.errorCode}","message":"${error.message.replace("\"", "'")}","timestamp":"${java.time.Instant.now()}"}""",
    )
}

/**
 * Заставляет репозиторий CSRF записать токен в cookie при каждом запросе.
 *
 * Ставится сразу после `CsrfFilter`. Spring Security откладывает генерацию токена
 * до момента, когда он понадобится, поэтому без этого фильтра cookie `XSRF-TOKEN`
 * появился бы только после первого защищённого запроса, а клиент не смог бы
 * его отправить. Фильтр читает токен заранее, и cookie приходит уже с первым ответом.
 */
class CsrfCookieFilter : OncePerRequestFilter() {

    /** Читает отложенный CSRF-токен, чтобы cookie ушёл с этим же ответом. */
    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, filterChain: FilterChain) {
        (request.getAttribute(CsrfToken::class.java.name) as CsrfToken?)?.token
        filterChain.doFilter(request, response)
    }
}
