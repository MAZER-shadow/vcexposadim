package ru.se.ifmo.presumption.support

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContext
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.test.context.support.WithSecurityContextFactory
import org.springframework.stereotype.Component
import ru.se.ifmo.presumption.repository.EmployeeRepository
import ru.se.ifmo.presumption.repository.EmployeeRoleRepository
import ru.se.ifmo.presumption.security.EmployeePrincipal

/** Выполняет тест от имени сотрудника из базы: настоящий `EmployeePrincipal`, а не заглушка. */
@Target(AnnotationTarget.FUNCTION, AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@org.springframework.security.test.context.support.WithSecurityContext(factory = WithEmployeeFactory::class)
annotation class WithEmployee(val login: String)

/** Загружает сотрудника с его ролями из базы и помещает его в контекст безопасности теста. */
@Component
class WithEmployeeFactory(
    private val employees: EmployeeRepository,
    private val employeeRoles: EmployeeRoleRepository,
) : WithSecurityContextFactory<WithEmployee> {

    override fun createSecurityContext(annotation: WithEmployee): SecurityContext = contextFor(annotation.login)

    /** Контекст безопасности сотрудника по логину — тот же, что подставляет аннотация. */
    fun contextFor(login: String): SecurityContext {
        val employee = employees.findByLogin(login)
            ?: throw IllegalStateException("В тестовой базе нет сотрудника с логином $login")
        val id = employee.employeeId!!
        val principal = EmployeePrincipal(id, employee.login, employeeRoles.findRoleCodes(id).toSet(), employee.fullName(), employee.passwordHash)
        return SecurityContextHolder.createEmptyContext().apply {
            authentication = UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.authorities)
        }
    }
}
