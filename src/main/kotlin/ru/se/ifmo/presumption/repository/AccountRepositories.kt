package ru.se.ifmo.presumption.repository

import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import ru.se.ifmo.presumption.domain.entity.Department
import ru.se.ifmo.presumption.domain.entity.Employee
import ru.se.ifmo.presumption.domain.entity.EmployeeRole
import ru.se.ifmo.presumption.domain.entity.EmployeeRoleId
import ru.se.ifmo.presumption.domain.entity.Role

/** Подразделения сотрудников. */
interface DepartmentRepository : JpaRepository<Department, Long> {

    /** Подразделение заданного типа (`investigation`, `court`, …). */
    fun findByDepartmentType(departmentType: String): Department?
}

/** Справочник ролей. */
interface RoleRepository : JpaRepository<Role, Long> {

    /** Роль по коду, например `JUDGE`. */
    fun findByCode(code: String): Role?

    /** Все роли с указанными кодами. */
    fun findByCodeIn(codes: Collection<String>): List<Role>
}

/** Учётные записи сотрудников. */
interface EmployeeRepository : JpaRepository<Employee, Long> {

    /** Учётная запись по логину; блокированные тоже находятся — блокировку проверяет сервис входа. */
    fun findByLogin(login: String): Employee?

    /** Активная учётная запись по идентификатору — так собирается сотрудник на каждый запрос. */
    fun findByEmployeeIdAndIsActiveTrue(employeeId: Long): Employee?

    /** Занят ли логин. */
    fun existsByLogin(login: String): Boolean

    /** Активные сотрудники, по алфавиту. */
    fun findByIsActiveTrueOrderByLastNameAscFirstNameAsc(pageable: Pageable): Page<Employee>

    /** Все сотрудники, включая заблокированных, по алфавиту — для администратора. */
    fun findAllByOrderByLastNameAscFirstNameAsc(pageable: Pageable): Page<Employee>
}

/** Связь «сотрудник — роль». */
interface EmployeeRoleRepository : JpaRepository<EmployeeRole, EmployeeRoleId> {

    /** Все связи сотрудника. */
    fun findByIdEmployeeId(employeeId: Long): List<EmployeeRole>

    /** Удалить все роли сотрудника — перед назначением нового набора. */
    fun deleteByIdEmployeeId(employeeId: Long)

    /** Коды ролей сотрудника одним запросом. */
    @Query("select r.code from EmployeeRole er join Role r on r.roleId = er.id.roleId where er.id.employeeId = :employeeId")
    fun findRoleCodes(@Param("employeeId") employeeId: Long): List<String>
}
