package ru.se.ifmo.presumption.security

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContext
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.web.context.HttpRequestResponseHolder
import org.springframework.security.web.context.SecurityContextRepository
import org.springframework.stereotype.Component
import org.springframework.web.util.WebUtils
import ru.se.ifmo.presumption.repository.EmployeeRepository
import ru.se.ifmo.presumption.repository.EmployeeRoleRepository

/**
 * Хранит вход в HTTP-сессии и собирает сотрудника заново на каждый запрос — один раз за запрос.
 *
 * В сессии лежит только идентификатор сотрудника. Роли и признак активности читаются
 * из базы при каждом запросе, поэтому блокировка учётной записи и смена роли
 * действуют уже на следующем запросе (FR-02).
 */
@Component
class EmployeeSessionContextRepository(
    private val employees: EmployeeRepository,
    private val employeeRoles: EmployeeRoleRepository,
) : SecurityContextRepository {

    /**
     * Собирает контекст безопасности для запроса: сотрудник читается из сессии и базы.
     *
     * В Spring Security 7 этот метод помечен устаревшим, но остаётся единственным абстрактным
     * методом интерфейса, поэтому реализуется здесь; отложенная загрузка построена на нём.
     *
     * База читается один раз за запрос. Контейнер может прогнать тот же запрос через фильтры ещё раз —
     * так он закрывает открытый поток уведомлений после ухода клиента; прочитанный сотрудник
     * запоминается в атрибуте запроса, и повторный проход базе не нужен — в том числе когда она недоступна.
     */
    @Suppress("OVERRIDE_DEPRECATION")
    override fun loadContext(requestResponseHolder: HttpRequestResponseHolder): SecurityContext {
        val request = requestResponseHolder.request
        (request.getAttribute(LOADED_CONTEXT) as? SecurityContext)?.let { return it }
        val context = load(request)
        request.setAttribute(LOADED_CONTEXT, context)
        return context
    }

    /** Сохраняет вход в сессию: в ней лежит только идентификатор сотрудника. */
    override fun saveContext(context: SecurityContext, request: HttpServletRequest, response: HttpServletResponse) {
        val principal = context.authentication?.principal as? EmployeePrincipal ?: return
        request.getSession().setAttribute(EMPLOYEE_ID_ATTRIBUTE, principal.id)
    }

    /** Проверяет, есть ли в сессии вход сотрудника. */
    override fun containsContext(request: HttpServletRequest): Boolean =
        WebUtils.getSessionAttribute(request, EMPLOYEE_ID_ATTRIBUTE) is Long

    private fun load(request: HttpServletRequest): SecurityContext {
        val context = SecurityContextHolder.createEmptyContext()
        val employeeId = WebUtils.getSessionAttribute(request, EMPLOYEE_ID_ATTRIBUTE) as? Long ?: return context

        val employee = employees.findByEmployeeIdAndIsActiveTrue(employeeId) ?: return context
        val principal = EmployeePrincipal(
            id = employeeId,
            login = employee.login,
            roles = employeeRoles.findRoleCodes(employeeId).toSet(),
            fullName = employee.fullName(),
            passwordHash = employee.passwordHash,
        )
        context.authentication = UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.authorities)
        return context
    }

    /** Завершает вход: удаляет сессию и контекст безопасности текущего потока. */
    fun logout(request: HttpServletRequest) {
        request.getSession().invalidate()
        SecurityContextHolder.clearContext()
    }

    companion object {
        const val EMPLOYEE_ID_ATTRIBUTE = "presumption.employeeId"

        /** Атрибут запроса с уже собранным контекстом — живёт ровно столько, сколько сам запрос. */
        private const val LOADED_CONTEXT = "presumption.loadedSecurityContext"
    }
}
