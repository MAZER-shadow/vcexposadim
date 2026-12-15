package ru.se.ifmo.presumption.domain.entity

import jakarta.persistence.Embeddable
import jakarta.persistence.EmbeddedId
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.io.Serializable
import java.time.Instant

/**
 * Подразделение, к которому относятся сотрудники (справочник).
 *
 * Тип [departmentType]: `investigation`, `prosecution`, `court`, `evidence`, `administration`.
 */
@Entity
@Table(name = "departments")
class Department {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var departmentId: Long? = null

    /** Название подразделения, уникально. */
    var name: String = ""

    /** Тип подразделения. */
    var departmentType: String = ""
}

/** Роль информационной системы (справочник `roles`). */
@Entity
@Table(name = "roles")
class Role {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var roleId: Long? = null

    /** Код роли, например `INVESTIGATOR`, `JUDGE`, `ADMIN`. */
    var code: String = ""

    /** Название роли по-русски. */
    var name: String = ""
}

/**
 * Учётная запись сотрудника.
 *
 * Пароль хранится только в виде BCrypt-хеша (NFR-04). Роли сотрудника — в [EmployeeRole].
 * Заблокированная учётная запись ([isActive] = false) не может войти (FR-02).
 */
@Entity
@Table(name = "employees")
class Employee {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var employeeId: Long? = null

    /** Логин для входа, уникален. */
    var login: String = ""

    /** BCrypt-хеш пароля. */
    var passwordHash: String = ""

    var lastName: String = ""
    var firstName: String = ""
    var middleName: String? = null

    var email: String? = null
    var phone: String? = null

    /** Подразделение сотрудника. */
    var departmentId: Long? = null

    /** Учётная запись активна и может использоваться для входа. */
    var isActive: Boolean = true

    var createdAt: Instant = Instant.now()

    /** ФИО одной строкой, для карточек и списков. */
    fun fullName(): String = fullNameOf(lastName, firstName, middleName)
}

/** ФИО одной строкой из частей: части разделяются пробелом, пустые пропускаются. */
fun fullNameOf(lastName: String, firstName: String, middleName: String?): String =
    listOf(lastName, firstName, middleName).mapNotNull { it?.takeIf(String::isNotBlank) }.joinToString(" ")

/** Составной ключ связи «сотрудник — роль». */
@Embeddable
data class EmployeeRoleId(
    var employeeId: Long = 0,
    var roleId: Long = 0,
) : Serializable

/** Связь «многие ко многим» между сотрудниками и ролями. */
@Entity
@Table(name = "employee_roles")
class EmployeeRole {

    @EmbeddedId
    var id: EmployeeRoleId = EmployeeRoleId()

    var assignedAt: Instant = Instant.now()
}
