package ru.se.ifmo.presumption.service

import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import ru.se.ifmo.presumption.domain.entity.Employee
import ru.se.ifmo.presumption.domain.entity.EmployeeRole
import ru.se.ifmo.presumption.domain.entity.EmployeeRoleId
import ru.se.ifmo.presumption.domain.entity.Role
import ru.se.ifmo.presumption.dto.ChangePasswordRequest
import ru.se.ifmo.presumption.dto.ChangeRolesRequest
import ru.se.ifmo.presumption.dto.CreateAccountRequest
import ru.se.ifmo.presumption.dto.EmployeeView
import ru.se.ifmo.presumption.dto.PageRequest
import ru.se.ifmo.presumption.dto.PageResponse
import ru.se.ifmo.presumption.dto.toResponse
import ru.se.ifmo.presumption.exception.BusinessRuleException
import ru.se.ifmo.presumption.exception.ConflictException
import ru.se.ifmo.presumption.exception.NotFoundException
import ru.se.ifmo.presumption.repository.DepartmentRepository
import ru.se.ifmo.presumption.repository.EmployeeRepository
import ru.se.ifmo.presumption.repository.EmployeeRoleRepository
import ru.se.ifmo.presumption.security.CurrentEmployee
import java.util.Locale

/**
 * Учётные записи (FR-02).
 *
 * Администратор создаёт и блокирует учётные записи и назначает роли. Роли не хранятся
 * в сессии, а читаются из базы на каждый запрос, поэтому изменение действует сразу.
 */
@Service
class AccountService(
    private val employees: EmployeeRepository,
    private val employeeRoles: EmployeeRoleRepository,
    private val departments: DepartmentRepository,
    private val dictionary: DictionaryService,
    private val encoder: PasswordEncoder,
    private val current: CurrentEmployee,
) {

    /** Список всех сотрудников, включая заблокированных. */
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional(readOnly = true)
    fun list(paging: PageRequest): PageResponse<EmployeeView> =
        employees.findAllByOrderByLastNameAscFirstNameAsc(paging.toPageable()).toResponse(::toView)

    /** Активные сотрудники — справочник для форм: кого назначить держателем или прокурором. */
    @Transactional(readOnly = true)
    fun listActive(paging: PageRequest, query: String?): PageResponse<EmployeeView> {
        val filtered = employees.findByIsActiveTrueOrderByLastNameAscFirstNameAsc(paging.toPageable())
        val needle = query?.trim()?.lowercase(Locale.ROOT)
        val content = if (needle.isNullOrEmpty()) filtered.content else filtered.content.filter {
            it.fullName().lowercase(Locale.ROOT).contains(needle) || it.login.lowercase(Locale.ROOT).contains(needle)
        }
        return PageResponse(content.map(::toView), filtered.number, filtered.size, filtered.totalElements, filtered.totalPages)
    }

    /** Карточка сотрудника по идентификатору. */
    @Transactional(readOnly = true)
    fun get(id: Long): EmployeeView = toView(find(id))

    /** Текущий сотрудник. */
    @Transactional(readOnly = true)
    fun me(): EmployeeView = toView(find(current.requireId()))

    /** Создаёт учётную запись с ролями; пароль сразу хранится как BCrypt-хеш (NFR-04). */
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    fun create(request: CreateAccountRequest): EmployeeView {
        val login = request.login.trim()
        if (employees.existsByLogin(login)) throw ConflictException("Логин «$login» уже занят")

        val roleEntities = dictionary.resolveRoles(request.roles)
        val departmentId = request.departmentId?.let { id ->
            departments.findById(id).orElse(null)?.departmentId ?: throw NotFoundException("Подразделение не найдено")
        }

        val employee = employees.save(
            Employee().also {
                it.login = login
                it.passwordHash = encode(request.password)
                it.lastName = request.lastName.trim()
                it.firstName = request.firstName.trim()
                it.middleName = request.middleName?.trim()?.ifBlank { null }
                it.email = request.email?.trim()?.ifBlank { null }
                it.phone = request.phone?.trim()?.ifBlank { null }
                it.departmentId = departmentId
            },
        )
        replaceRoles(employee, roleEntities)
        return toView(employee)
    }

    /** Блокирует или разблокирует учётную запись. Заблокированная не может войти. */
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    fun setBlocked(id: Long, blocked: Boolean): EmployeeView {
        if (id == current.requireId()) throw BusinessRuleException("Нельзя заблокировать собственную учётную запись")
        val employee = find(id)
        employee.isActive = !blocked
        return toView(employee)
    }

    /** Заменяет набор ролей учётной записи; применяется уже на следующем запросе. */
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    fun changeRoles(id: Long, request: ChangeRolesRequest): EmployeeView {
        if (id == current.requireId()) throw BusinessRuleException("Нельзя менять роли собственной учётной записи")
        val employee = find(id)
        replaceRoles(employee, dictionary.resolveRoles(request.roles))
        return toView(employee)
    }

    /** Меняет пароль текущего сотрудника. */
    @Transactional
    fun changePassword(request: ChangePasswordRequest) {
        find(current.requireId()).passwordHash = encode(request.newPassword)
    }

    /** Сотрудник по идентификатору или ошибка «не найдено». */
    fun find(id: Long): Employee = employees.findById(id).orElse(null) ?: throw NotFoundException("Сотрудник не найден")

    private fun replaceRoles(employee: Employee, roles: List<Role>) {
        val id = employee.employeeId ?: return
        employeeRoles.deleteByIdEmployeeId(id)
        roles.forEach { role ->
            employeeRoles.save(EmployeeRole().also { it.id = EmployeeRoleId(id, role.roleId!!) })
        }
    }

    private fun encode(password: String): String = encoder.encode(password) ?: error("Не удалось вычислить хеш пароля")

    private fun toView(employee: Employee): EmployeeView {
        val id = employee.employeeId ?: 0L
        return EmployeeView(
            id = id,
            login = employee.login,
            lastName = employee.lastName,
            firstName = employee.firstName,
            middleName = employee.middleName,
            fullName = employee.fullName(),
            email = employee.email,
            phone = employee.phone,
            departmentId = employee.departmentId,
            departmentName = dictionary.departmentName(employee.departmentId),
            roles = employeeRoles.findRoleCodes(id).sorted(),
            active = employee.isActive,
        )
    }
}
