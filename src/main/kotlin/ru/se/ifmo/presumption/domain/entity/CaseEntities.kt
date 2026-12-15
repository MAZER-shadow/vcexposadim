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
import ru.se.ifmo.presumption.domain.enums.CaseStatusCode
import ru.se.ifmo.presumption.domain.enums.DeadlineStatus
import java.io.Serializable
import java.time.Instant
import java.time.LocalDate

/**
 * Физическое лицо, участвующее в уголовных делах.
 *
 * У лица нет учётной записи: в системе оно выступает только как участник дела.
 * Процессуальный статус хранится не здесь, а в связи [CasePerson] — отдельно для каждого дела.
 */
@Entity
@Table(name = "persons")
class Person {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var personId: Long? = null

    var lastName: String = ""
    var firstName: String = ""
    var middleName: String? = null
    var birthDate: LocalDate? = null
    var email: String? = null
    var phone: String? = null
    var createdAt: Instant = Instant.now()

    /** ФИО одной строкой, для карточек и списков. */
    fun fullName(): String = listOf(lastName, firstName, middleName).mapNotNull { it?.takeIf(String::isNotBlank) }.joinToString(" ")
}

/** Категория уголовного дела (справочник). */
@Entity
@Table(name = "case_categories")
class CaseCategory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var categoryId: Long? = null

    /** Код категории, например `THEFT`, `FRAUD`, `VIOLENCE`. */
    var code: String = ""

    var name: String = ""
}

/** Статус жизненного цикла дела (справочник). Коды перечислены в [CaseStatusCode]. */
@Entity
@Table(name = "case_statuses")
class CaseStatus {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var statusId: Long? = null

    /** Код статуса, например `registered`, `hearing`, `archived`. */
    var code: String = ""

    var name: String = ""

    /** Признак конечного статуса (`completed`, `archived`). */
    var isFinal: Boolean = false
}

/**
 * Процессуальная роль лица в деле (справочник этапа 2: подозреваемый, обвиняемый, потерпевший, свидетель, иное).
 * Сама по себе роль не означает виновности (FR-23).
 */
@Entity
@Table(name = "procedural_roles")
class ProceduralRole {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var proceduralRoleId: Long? = null

    /** Код роли, например `suspect`, `accused`, `victim`, `witness`. */
    var code: String = ""

    var name: String = ""
}

/** Тип доказательства (справочник): документ, фотоматериал, цифровой носитель и т.д. */
@Entity
@Table(name = "evidence_types")
class EvidenceType {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var evidenceTypeId: Long? = null

    /** Код типа, например `document`, `digital`, `physical`. */
    var code: String = ""

    var name: String = ""
}

/**
 * Уголовное дело.
 *
 * Внешние ключи хранятся как идентификаторы, без объектных связей: так нет ленивых прокси
 * и лишних запросов. Допустимые переходы статуса проверяет триггер `fn_check_case_status`.
 */
@Entity
@Table(name = "criminal_cases")
class CriminalCase {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var caseId: Long? = null

    /** Номер дела, уникален (FR-03). */
    var caseNumber: String = ""

    var registrationDate: LocalDate = LocalDate.now()

    /** Статья УК. */
    var articleCode: String = ""

    var categoryId: Long = 0

    /** Текущий статус дела. */
    var statusId: Long = 0

    /** Следователь, который ведёт дело. */
    var investigatorId: Long = 0

    var departmentId: Long = 0

    var investigationDeadline: LocalDate? = null
    var limitationDate: LocalDate? = null

    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    var shortDescription: String? = null

    var createdAt: Instant = Instant.now()
    var updatedAt: Instant = Instant.now()
}

/** Составной ключ связи «дело — лицо — процессуальная роль». */
@Embeddable
data class CasePersonId(
    var caseId: Long = 0,
    var personId: Long = 0,
    var proceduralRoleId: Long = 0,
) : Serializable

/**
 * Участник дела: связь лица с делом с процессуальной ролью.
 *
 * Процессуальный статус (`suspect`, `accused`, …) хранится только здесь и отдельно
 * от результата приговора — так обеспечивается презумпция невиновности (FR-23).
 * Одно лицо может участвовать в нескольких делах с разными ролями (FR-05).
 */
@Entity
@Table(name = "case_persons")
class CasePerson {

    @EmbeddedId
    var id: CasePersonId = CasePersonId()

    /** Начало действия роли. */
    var validFrom: LocalDate = LocalDate.now()

    /** Конец действия роли; `null` — роль действует. */
    var validTo: LocalDate? = null

    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    var note: String? = null
}

/** Контрольный срок дела. По срокам процедура этапа 2 создаёт напоминания (FR-06). */
@Entity
@Table(name = "case_deadlines")
class CaseDeadline {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var deadlineId: Long? = null

    var caseId: Long = 0

    /** Тип срока, например `investigation`, `hearing_preparation`. */
    var deadlineType: String = ""

    /** Когда срок наступает. */
    var dueAt: Instant = Instant.now()

    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    var description: String = ""

    var status: DeadlineStatus = DeadlineStatus.OPEN

    /** Сотрудник, который задал срок. */
    var createdBy: Long = 0

    var createdAt: Instant = Instant.now()
}

/**
 * Запись истории изменения статуса дела.
 *
 * Пишется только триггером `fn_record_case_status`; приложение читает её, но не изменяет.
 */
@Entity
@Table(name = "case_status_history")
class CaseStatusHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var historyId: Long? = null

    var caseId: Long = 0

    /** `null` у самой первой записи, когда дело создано сразу в статусе `registered`. */
    var oldStatusId: Long? = null
    var newStatusId: Long = 0

    /** Сотрудник, изменивший статус; берётся из настройки соединения `app.employee_id`. */
    var changedBy: Long? = null
    var changedAt: Instant = Instant.now()

    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    var comment: String? = null
}
