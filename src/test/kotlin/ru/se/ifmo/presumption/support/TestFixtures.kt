package ru.se.ifmo.presumption.support

import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Component
import ru.se.ifmo.presumption.domain.entity.Employee
import ru.se.ifmo.presumption.domain.entity.EmployeeRole
import ru.se.ifmo.presumption.domain.entity.EmployeeRoleId
import ru.se.ifmo.presumption.domain.entity.ProsecutorCategory
import ru.se.ifmo.presumption.domain.entity.ProsecutorCategoryId
import ru.se.ifmo.presumption.domain.entity.ProsecutorProfile
import ru.se.ifmo.presumption.domain.enums.RoleCode
import ru.se.ifmo.presumption.repository.CaseCategoryRepository
import ru.se.ifmo.presumption.repository.DepartmentRepository
import ru.se.ifmo.presumption.repository.EmployeeRepository
import ru.se.ifmo.presumption.repository.EmployeeRoleRepository
import ru.se.ifmo.presumption.repository.ProsecutorCategoryRepository
import ru.se.ifmo.presumption.repository.ProsecutorProfileRepository
import ru.se.ifmo.presumption.repository.RoleRepository
import java.util.UUID

/**
 * Сотрудники для интеграционных тестов: по одному на роль, с фиксированными логинами.
 *
 * Контекст Spring и контейнер с базой общие для всех тестовых классов, поэтому создание
 * идемпотентно: `ensureUsers()` находят уже созданных и ничего не дублируют.
 * В тестах сотрудники подставляются аннотацией [WithEmployee].
 */
@Component
class TestFixtures(
    private val employees: EmployeeRepository,
    private val employeeRoles: EmployeeRoleRepository,
    private val roles: RoleRepository,
    private val departments: DepartmentRepository,
    private val profiles: ProsecutorProfileRepository,
    private val prosecutorCategories: ProsecutorCategoryRepository,
    private val categories: CaseCategoryRepository,
    private val encoder: PasswordEncoder,
    private val jdbc: JdbcTemplate,
) {

    /** Учётные записи для тестов: логин — роли. */
    val users = mapOf(
        INVESTIGATOR to setOf(RoleCode.INVESTIGATOR),
        INVESTIGATOR_2 to setOf(RoleCode.INVESTIGATOR),
        PROSECUTOR to setOf(RoleCode.PROSECUTOR),
        PROSECUTOR_2 to setOf(RoleCode.PROSECUTOR),
        HEAD to setOf(RoleCode.PROSECUTOR_HEAD),
        JUDGE to setOf(RoleCode.JUDGE),
        JUDGE_2 to setOf(RoleCode.JUDGE),
        CLERK to setOf(RoleCode.COURT_CLERK),
        EVIDENCE_OFFICER to setOf(RoleCode.EVIDENCE_OFFICER),
        ADMIN to setOf(RoleCode.ADMIN),
    )

    /** Пароль всех тестовых учётных записей. */
    val password = "password"

    /** Создаёт сотрудников при старте тестового контекста, чтобы они были готовы к любому сценарию. */
    @jakarta.annotation.PostConstruct
    fun init() = ensureUsers()

    /** Создаёт недостающих сотрудников, их роли и профили прокуроров. */
    fun ensureUsers() {
        users.forEach { (login, roleCodes) ->
            val departmentType = when {
                RoleCode.INVESTIGATOR in roleCodes -> "investigation"
                roleCodes.any { it == RoleCode.PROSECUTOR || it == RoleCode.PROSECUTOR_HEAD } -> "prosecution"
                roleCodes.any { it == RoleCode.JUDGE || it == RoleCode.COURT_CLERK } -> "court"
                RoleCode.EVIDENCE_OFFICER in roleCodes -> "evidence"
                else -> "administration"
            }
            val employee = employees.findByLogin(login) ?: employees.save(
                Employee().also {
                    it.login = login
                    it.passwordHash = encoder.encode(password) ?: error("хеш")
                    it.lastName = "Тестов"
                    it.firstName = login.replaceFirstChar(Char::uppercase)
                    it.departmentId = departments.findByDepartmentType(departmentType)?.departmentId
                },
            )
            val id = employee.employeeId!!
            roleCodes.forEach { role ->
                val roleId = roles.findByCode(role.code)!!.roleId!!
                if (!employeeRoles.existsById(EmployeeRoleId(id, roleId))) {
                    employeeRoles.save(EmployeeRole().also { it.id = EmployeeRoleId(id, roleId) })
                }
            }
            if (RoleCode.PROSECUTOR in roleCodes && profiles.findById(id).isEmpty) {
                profiles.save(ProsecutorProfile().also { it.employeeId = id; it.maxActiveCases = 3 })
            }
        }
        // Специализации: первый прокурор — хищения, второй — мошенничество
        linkCategory(PROSECUTOR, "THEFT")
        linkCategory(PROSECUTOR_2, "FRAUD")
    }

    /** Идентификатор тестового сотрудника по логину. */
    fun employeeId(login: String): Long = employees.findByLogin(login)!!.employeeId!!

    /**
     * Новый сотрудник для теста с уникальным логином.
     * Нужен там, где тест меняет профиль или роли: чужие сценарии не должны пострадать.
     */
    fun newEmployee(roleCodes: Set<RoleCode>, lastName: String = "Тестов"): String =
        saveEmployee("it-" + UUID.randomUUID().toString().take(10), roleCodes, lastName, null)

    /**
     * Сотрудники с одинаковыми фамилией и именем — так проверяют, что список с равным ключом сортировки
     * не теряет и не повторяет строки между страницами. Возвращает логины по порядку создания.
     */
    fun newNamesakes(count: Int, roleCodes: Set<RoleCode>, lastName: String): List<String> {
        val marker = UUID.randomUUID().toString().take(8)
        return (1..count).map { index -> saveEmployee("it-namesake-$marker-$index", roleCodes, lastName, "Тёзка") }
    }

    /** Сохраняет сотрудника с логином [login] и ролями [roleCodes]; без [firstName] имя совпадает с логином. */
    private fun saveEmployee(login: String, roleCodes: Set<RoleCode>, lastName: String, firstName: String?): String {
        val departmentType = when {
            RoleCode.INVESTIGATOR in roleCodes -> "investigation"
            roleCodes.any { it == RoleCode.PROSECUTOR || it == RoleCode.PROSECUTOR_HEAD } -> "prosecution"
            roleCodes.any { it == RoleCode.JUDGE || it == RoleCode.COURT_CLERK } -> "court"
            RoleCode.EVIDENCE_OFFICER in roleCodes -> "evidence"
            else -> "administration"
        }
        val employee = employees.save(
            Employee().also {
                it.login = login
                it.passwordHash = encoder.encode(password) ?: error("хеш")
                it.lastName = lastName
                it.firstName = firstName ?: login
                it.departmentId = departments.findByDepartmentType(departmentType)?.departmentId
            },
        )
        roleCodes.forEach { role ->
            employeeRoles.save(EmployeeRole().also { it.id = EmployeeRoleId(employee.employeeId!!, roles.findByCode(role.code)!!.roleId!!) })
        }
        return login
    }

    /** Новый прокурор с профилем и специализацией; возвращает логин. [lastName] задаёт фамилию — так тесты ищут своих прокуроров. */
    fun newProsecutor(vararg categoryCodes: String, lastName: String = "Тестов", maxActiveCases: Int = 3): String {
        val login = newEmployee(setOf(RoleCode.PROSECUTOR), lastName)
        val id = employeeId(login)
        profiles.save(ProsecutorProfile().also { it.employeeId = id; it.maxActiveCases = maxActiveCases })
        categoryCodes.forEach { code ->
            prosecutorCategories.save(ProsecutorCategory().also { it.id = ProsecutorCategoryId(id, categories.findByCode(code)!!.categoryId!!) })
        }
        return login
    }

    /** Уникальный номер дела для теста. */
    fun caseNumber(): String = "IT-${UUID.randomUUID().toString().take(12).uppercase()}"

    /** Идентификатор статуса дела по коду. */
    fun statusId(code: String): Long = jdbc.queryForObject("select status_id from case_statuses where code = ?", Long::class.java, code)!!

    private fun linkCategory(login: String, categoryCode: String) {
        val employeeId = employeeId(login)
        val categoryId = categories.findByCode(categoryCode)!!.categoryId!!
        if (!prosecutorCategories.existsById(ProsecutorCategoryId(employeeId, categoryId))) {
            prosecutorCategories.save(ProsecutorCategory().also { it.id = ProsecutorCategoryId(employeeId, categoryId) })
        }
    }

    companion object {
        const val INVESTIGATOR = "it-investigator"
        const val INVESTIGATOR_2 = "it-investigator2"
        const val PROSECUTOR = "it-prosecutor"
        const val PROSECUTOR_2 = "it-prosecutor2"
        const val HEAD = "it-head"
        const val JUDGE = "it-judge"
        const val JUDGE_2 = "it-judge2"
        const val CLERK = "it-clerk"
        const val EVIDENCE_OFFICER = "it-evidence"
        const val ADMIN = "it-admin"
    }
}
