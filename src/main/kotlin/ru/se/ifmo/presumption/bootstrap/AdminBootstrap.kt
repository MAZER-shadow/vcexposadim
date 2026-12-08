package ru.se.ifmo.presumption.bootstrap

import org.slf4j.LoggerFactory
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import ru.se.ifmo.presumption.config.AppProperties
import ru.se.ifmo.presumption.domain.entity.Department
import ru.se.ifmo.presumption.domain.entity.Employee
import ru.se.ifmo.presumption.domain.entity.EmployeeRole
import ru.se.ifmo.presumption.domain.entity.EmployeeRoleId
import ru.se.ifmo.presumption.domain.enums.RoleCode
import ru.se.ifmo.presumption.repository.DepartmentRepository
import ru.se.ifmo.presumption.repository.EmployeeRepository
import ru.se.ifmo.presumption.repository.EmployeeRoleRepository
import ru.se.ifmo.presumption.repository.RoleRepository

/**
 * Создаёт первого администратора при запуске на пустой базе.
 *
 * Без него в систему нельзя войти, а учётные записи создаёт только администратор.
 * Логин и пароль берутся из настроек `app.admin.*`; на сервере пароль задают
 * переменной окружения `APP_ADMIN_PASSWORD`.
 */
@Component
class AdminBootstrap(
    private val properties: AppProperties,
    private val employees: EmployeeRepository,
    private val employeeRoles: EmployeeRoleRepository,
    private val roles: RoleRepository,
    private val departments: DepartmentRepository,
    private val passwordEncoder: PasswordEncoder,
) : ApplicationRunner {

    private val log = LoggerFactory.getLogger(javaClass)

    /** Если сотрудников нет вообще — создаёт администратора с ролью ADMIN. */
    @Transactional
    override fun run(args: ApplicationArguments) {
        if (employees.count() > 0) return

        val adminRole = roles.findByCode(RoleCode.ADMIN.code) ?: error("В справочнике нет роли ADMIN")
        val department = departments.findByDepartmentType("administration")
            ?: departments.save(Department().also { it.name = "Администрация системы"; it.departmentType = "administration" })

        val admin = employees.save(
            Employee().also {
                it.login = properties.admin.login
                it.passwordHash = passwordEncoder.encode(properties.admin.password) ?: error("Не удалось вычислить хеш пароля")
                it.lastName = properties.admin.lastName
                it.firstName = properties.admin.firstName
                it.middleName = properties.admin.middleName
                it.departmentId = department.departmentId
            },
        )
        employeeRoles.save(EmployeeRole().also { it.id = EmployeeRoleId(admin.employeeId!!, adminRole.roleId!!) })

        log.warn("База была пуста: создан администратор «{}». Смените пароль (APP_ADMIN_PASSWORD).", properties.admin.login)
    }
}
