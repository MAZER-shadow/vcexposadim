package ru.se.ifmo.presumption.security

import org.springframework.security.authentication.DisabledException
import org.springframework.security.core.userdetails.UserDetails
import org.springframework.security.core.userdetails.UserDetailsService
import org.springframework.security.core.userdetails.UsernameNotFoundException
import org.springframework.stereotype.Service
import ru.se.ifmo.presumption.repository.EmployeeRepository
import ru.se.ifmo.presumption.repository.EmployeeRoleRepository

/**
 * Загружает учётную запись по логину для проверки пароля (FR-01).
 *
 * Заблокированная учётная запись не проходит проверку (FR-02). Сообщение об ошибке
 * не раскрывает, существует ли логин.
 */
@Service
class EmployeeUserDetailsService(
    private val employees: EmployeeRepository,
    private val employeeRoles: EmployeeRoleRepository,
) : UserDetailsService {

    /** Находит активного сотрудника с его ролями; иначе сообщает, что вход невозможен. */
    override fun loadUserByUsername(login: String): UserDetails {
        val employee = employees.findByLogin(login) ?: throw UsernameNotFoundException("Неверный логин или пароль")
        if (!employee.isActive) throw DisabledException("Неверный логин или пароль")

        val id = employee.employeeId ?: throw UsernameNotFoundException("Неверный логин или пароль")
        return EmployeePrincipal(
            id = id,
            login = employee.login,
            roles = employeeRoles.findRoleCodes(id).toSet(),
            fullName = employee.fullName(),
            passwordHash = employee.passwordHash,
        )
    }
}
