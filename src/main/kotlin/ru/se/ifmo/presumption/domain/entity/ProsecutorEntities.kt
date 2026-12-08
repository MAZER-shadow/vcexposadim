package ru.se.ifmo.presumption.domain.entity

import jakarta.persistence.Embeddable
import jakarta.persistence.EmbeddedId
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import java.io.Serializable
import java.time.Instant

/**
 * Профиль прокурора: нагрузка, доступность и заметка о специализации.
 *
 * Профиль есть только у сотрудника с ролью `PROSECUTOR`; идентификатор профиля совпадает
 * с идентификатором сотрудника (связь 1:0..1 с `employees`).
 */
@Entity
@Table(name = "prosecutor_profiles")
class ProsecutorProfile {

    @Id
    var employeeId: Long = 0

    /** Сколько дел прокурор может вести одновременно. */
    var maxActiveCases: Int = 10

    /** Доступен ли прокурор для новых назначений. */
    var isAvailable: Boolean = true

    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    var specializationNote: String? = null
}

/** Составной ключ связи «прокурор — категория дел». */
@Embeddable
data class ProsecutorCategoryId(
    var employeeId: Long = 0,
    var categoryId: Long = 0,
) : Serializable

/** Специализация прокурора: категории дел, которые он готов вести. */
@Entity
@Table(name = "prosecutor_categories")
class ProsecutorCategory {

    @EmbeddedId
    var id: ProsecutorCategoryId = ProsecutorCategoryId()
}

/**
 * Назначение прокурора на дело — одна строка истории назначений.
 *
 * Действующее назначение имеет [endedAt] = `null`; на одном деле не может быть двух
 * действующих назначений (частичный уникальный индекс `ux_one_active_assignment`).
 * Записывается только функцией этапа 2 `fn_assign_prosecutor`; приложение лишь читает.
 */
@Entity
@Table(name = "prosecutor_assignments")
class ProsecutorAssignment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var assignmentId: Long? = null

    var caseId: Long = 0

    /** Назначенный прокурор. */
    var prosecutorId: Long = 0

    /** Руководитель или администратор, выполнивший назначение. */
    var assignedBy: Long = 0
    var assignedAt: Instant = Instant.now()

    /** Когда назначение закрыто; `null` — назначение действует. */
    var endedAt: Instant? = null

    /** Причина назначения, обязательна при несовпадении специализации (FR-14). */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    var reason: String? = null
}
