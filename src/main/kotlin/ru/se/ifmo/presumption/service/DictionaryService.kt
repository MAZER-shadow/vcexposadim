package ru.se.ifmo.presumption.service

import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import ru.se.ifmo.presumption.domain.entity.CaseStatus
import ru.se.ifmo.presumption.domain.entity.Role
import ru.se.ifmo.presumption.domain.entity.Courtroom
import ru.se.ifmo.presumption.domain.entity.Department
import ru.se.ifmo.presumption.domain.enums.CaseStatusCode
import ru.se.ifmo.presumption.domain.enums.RoleCode
import ru.se.ifmo.presumption.dto.CourtroomView
import ru.se.ifmo.presumption.dto.CreateCourtroomRequest
import ru.se.ifmo.presumption.dto.CreateDepartmentRequest
import ru.se.ifmo.presumption.dto.DictionaryItemView
import ru.se.ifmo.presumption.dto.DictionaryView
import ru.se.ifmo.presumption.dto.ItemView
import ru.se.ifmo.presumption.exception.ConflictException
import ru.se.ifmo.presumption.exception.NotFoundException
import ru.se.ifmo.presumption.exception.ValidationException
import ru.se.ifmo.presumption.repository.CaseCategoryRepository
import ru.se.ifmo.presumption.repository.CaseStatusRepository
import ru.se.ifmo.presumption.repository.CourtroomRepository
import ru.se.ifmo.presumption.repository.DepartmentRepository
import ru.se.ifmo.presumption.repository.EmployeeRepository
import ru.se.ifmo.presumption.repository.EvidenceTypeRepository
import ru.se.ifmo.presumption.repository.ProceduralRoleRepository
import ru.se.ifmo.presumption.repository.RoleRepository

/**
 * Справочники: роли, статусы, категории, типы доказательств, подразделения, залы.
 *
 * Идентификаторы строк справочников не фиксированы, поэтому сервисы обращаются к ним
 * по коду. Здесь же — имена сотрудников для карточек.
 */
@Service
class DictionaryService(
    private val roles: RoleRepository,
    private val statuses: CaseStatusRepository,
    private val categories: CaseCategoryRepository,
    private val proceduralRoles: ProceduralRoleRepository,
    private val evidenceTypes: EvidenceTypeRepository,
    private val departments: DepartmentRepository,
    private val courtrooms: CourtroomRepository,
    private val employees: EmployeeRepository,
) {

    /** Идентификатор роли по коду. */
    fun roleId(code: RoleCode): Long = roles.findByCode(code.code)?.roleId ?: missing("роль", code.code)

    /** Идентификатор статуса дела по коду. */
    fun statusId(code: CaseStatusCode): Long = statuses.findByCode(code.code)?.statusId ?: missing("статус дела", code.code)

    /** Статус дела по строковому коду из запроса; неизвестный код — ошибка проверки. */
    fun statusByCode(code: String): CaseStatus =
        statuses.findByCode(code.trim()) ?: throw ValidationException("Неизвестный статус дела: $code")

    /** Статус дела по идентификатору. */
    fun status(statusId: Long): CaseStatus = statuses.findById(statusId).orElse(null) ?: missingById("статус дела", statusId)

    /** Идентификатор категории по коду. */
    fun categoryId(code: String): Long = categories.findByCode(code.trim())?.categoryId ?: throw ValidationException("Неизвестная категория дела: $code")

    /** Название категории по идентификатору. */
    fun categoryName(categoryId: Long): String? = categories.findById(categoryId).orElse(null)?.name

    /** Идентификатор процессуальной роли по коду. */
    fun proceduralRoleId(code: String): Long =
        proceduralRoles.findByCode(code.trim())?.proceduralRoleId ?: throw ValidationException("Неизвестная процессуальная роль: $code")

    /** Название процессуальной роли по идентификатору. */
    fun proceduralRoleName(id: Long): String? = proceduralRoles.findById(id).orElse(null)?.name

    /** Идентификатор типа доказательства по коду. */
    fun evidenceTypeId(code: String): Long =
        evidenceTypes.findByCode(code.trim())?.evidenceTypeId ?: throw ValidationException("Неизвестный тип доказательства: $code")

    /** Название типа доказательства по идентификатору. */
    fun evidenceTypeName(id: Long): String? = evidenceTypes.findById(id).orElse(null)?.name

    /** Название подразделения по идентификатору. */
    fun departmentName(id: Long?): String? = id?.let { departments.findById(it).orElse(null)?.name }

    /** ФИО сотрудника по идентификатору. */
    fun employeeName(id: Long?): String? = id?.let { employees.findById(it).orElse(null)?.fullName() }

    /** ФИО нескольких сотрудников одним запросом. */
    fun employeeNames(ids: Collection<Long>): Map<Long, String> {
        val unique = ids.filterNotNull().distinct()
        if (unique.isEmpty()) return emptyMap()
        return employees.findAllById(unique).mapNotNull { e -> e.employeeId?.let { it to e.fullName() } }.toMap()
    }

    /** Все справочники одним ответом; идентификаторы строк нужны интерфейсу, чтобы называть ссылки в журнале действий по именам. */
    fun all(): DictionaryView = DictionaryView(
        roles = roles.findAll().sortedBy { it.roleId }.map { DictionaryItemView(it.roleId!!, it.code, it.name) },
        caseStatuses = statuses.findAll().sortedBy { it.statusId }.map { DictionaryItemView(it.statusId!!, it.code, it.name) },
        caseCategories = categories.findAll().sortedBy { it.categoryId }.map { DictionaryItemView(it.categoryId!!, it.code, it.name) },
        proceduralRoles = proceduralRoles.findAll().sortedBy { it.proceduralRoleId }.map { DictionaryItemView(it.proceduralRoleId!!, it.code, it.name) },
        evidenceTypes = evidenceTypes.findAll().sortedBy { it.evidenceTypeId }.map { DictionaryItemView(it.evidenceTypeId!!, it.code, it.name) },
        departments = departments.findAll().sortedBy { it.departmentId }.map { ItemView(it.departmentId!!, it.name) },
        courtrooms = courtrooms.findByIsActiveTrueOrderByName().map(::toCourtroomView),
    )

    /** Список активных залов; с includeInactive — и выключенные, чтобы администратор мог включить зал снова. */
    fun courtrooms(includeInactive: Boolean = false): List<CourtroomView> =
        (if (includeInactive) courtrooms.findAllByOrderByIsActiveDescNameAsc() else courtrooms.findByIsActiveTrueOrderByName())
            .map(::toCourtroomView)

    /** Создаёт зал (только администратор); название уникально — как у подразделения. */
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    fun createCourtroom(request: CreateCourtroomRequest): CourtroomView {
        val name = request.name.trim()
        if (courtrooms.findAll().any { it.name.equals(name, ignoreCase = true) }) {
            throw ConflictException("Зал с таким названием уже существует")
        }
        val courtroom = courtrooms.save(
            Courtroom().also {
                it.name = name
                it.location = request.location?.trim()?.ifBlank { null }
                it.capacity = request.capacity
            },
        )
        return toCourtroomView(courtroom)
    }

    /** Включает или выключает зал: в выключенный зал заседания не назначаются (только администратор). */
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    fun setCourtroomActive(id: Long, active: Boolean): CourtroomView {
        val courtroom = courtrooms.findById(id).orElse(null) ?: throw NotFoundException("Зал не найден")
        courtroom.isActive = active
        return toCourtroomView(courtroom)
    }

    /** Создаёт подразделение (только администратор). */
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    fun createDepartment(request: CreateDepartmentRequest): ItemView {
        val type = request.departmentType.trim()
        if (type !in setOf("investigation", "prosecution", "court", "evidence", "administration")) {
            throw ValidationException("Неизвестный тип подразделения: $type")
        }
        if (departments.findAll().any { it.name.equals(request.name.trim(), ignoreCase = true) }) {
            throw ConflictException("Подразделение с таким названием уже существует")
        }
        val department = departments.save(Department().also { it.name = request.name.trim(); it.departmentType = type })
        return ItemView(department.departmentId!!, department.name)
    }

    /** Находит роли по кодам; неизвестный код — ошибка проверки. */
    fun resolveRoles(codes: Collection<String>): List<Role> {
        val unique = codes.map(String::trim).filter(String::isNotEmpty).distinct()
        val found = roles.findByCodeIn(unique)
        val missing = unique.filter { code -> found.none { it.code == code } }
        if (missing.isNotEmpty()) throw ValidationException("Неизвестные роли: ${missing.joinToString()}")
        return found
    }

    private fun toCourtroomView(c: Courtroom) = CourtroomView(c.courtroomId!!, c.name, c.location, c.capacity, c.isActive)

    private fun missing(what: String, code: String): Nothing = throw IllegalStateException("В справочнике нет элемента «$what» с кодом $code")

    private fun missingById(what: String, id: Long): Nothing = throw IllegalStateException("В справочнике нет элемента «$what» с идентификатором $id")
}
