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

    /**
     * Сотрудники с поиском по ФИО и логину и отбором по роли. Все условия применяются в запросе,
     * до разбиения на страницы: страница выходит полной, а «всего» считает только подходящие записи.
     * [needle] — шаблон `LIKE` в нижнем регистре, `null` — без поиска; [role] — код роли, `null` — любая;
     * [activeOnly] оставляет только активные учётные записи — так устроен справочник сотрудников для форм,
     * без него выдаются и заблокированные — это список учётных записей администратора.
     */
    @Query(
        """
        select e from Employee e
        where (:activeOnly = false or e.isActive = true)
          and (:needle is null
               or lower(concat(e.lastName, ' ', e.firstName, ' ', coalesce(e.middleName, ''), ' ', e.login)) like :needle escape '\')
          and (:role is null or exists (
              select er.id from EmployeeRole er join Role r on r.roleId = er.id.roleId
               where er.id.employeeId = e.employeeId and r.code = :role))
        order by e.lastName, e.firstName, e.employeeId
        """,
    )
    fun search(
        @Param("needle") needle: String?,
        @Param("role") role: String?,
        @Param("activeOnly") activeOnly: Boolean,
        pageable: Pageable,
    ): Page<Employee>
}

/** Строка пакетного запроса ролей: сотрудник и код одной его роли. */
interface EmployeeRoleCodeRow {
    val employeeId: Long
    val code: String
}

/** Связь «сотрудник — роль». */
interface EmployeeRoleRepository : JpaRepository<EmployeeRole, EmployeeRoleId> {

    /** Удалить все роли сотрудника — перед назначением нового набора. */
    fun deleteByIdEmployeeId(employeeId: Long)

    /** Коды ролей сотрудника одним запросом. */
    @Query("select r.code from EmployeeRole er join Role r on r.roleId = er.id.roleId where er.id.employeeId = :employeeId")
    fun findRoleCodes(@Param("employeeId") employeeId: Long): List<String>

    /** Коды ролей нескольких сотрудников одним запросом — для списков. */
    @Query(
        "select er.id.employeeId as employeeId, r.code as code " +
            "from EmployeeRole er join Role r on r.roleId = er.id.roleId " +
            "where er.id.employeeId in :employeeIds",
    )
    fun findRoleCodesByEmployeeIds(@Param("employeeIds") employeeIds: Collection<Long>): List<EmployeeRoleCodeRow>
}
