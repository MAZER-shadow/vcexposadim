package ru.se.ifmo.presumption.domain.entity

import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import ru.se.ifmo.presumption.domain.enums.VerdictOutcome
import java.time.Instant
import java.time.LocalDate

/**
 * Приговор — итоговое судебное решение по делу (FR-19).
 *
 * Хранится отдельно от процессуального статуса лиц: приговор не меняет статус участника
 * и не порождает признака «виновен» у лица (FR-23). Роль судьи и дату проверяет триггер этапа 2.
 */
@Entity
@Table(name = "verdicts")
class Verdict {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var verdictId: Long? = null

    var caseId: Long = 0

    /** Судья, вынесший приговор. */
    var judgeId: Long = 0

    var verdictDate: LocalDate = LocalDate.now()

    /** Результат: обвинительный, оправдательный или прекращение дела. */
    var outcome: VerdictOutcome = VerdictOutcome.ACQUITTAL

    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    var penaltyDescription: String? = null

    /** Срок лишения свободы в месяцах; только для обвинительного приговора со сроком. */
    var imprisonmentMonths: Int? = null

    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    var summary: String = ""

    /** Итоговый приговор; на дело — не более одного (индекс `ux_one_final_verdict`). */
    var isFinal: Boolean = true

    var effectiveDate: LocalDate? = null

    /** Путь к документу приговора в хранилище. */
    var documentPath: String? = null

    var createdAt: Instant = Instant.now()
}

/**
 * Архивная карточка завершённого дела.
 *
 * Триггер этапа 2 проверяет, что запись ссылается на итоговый приговор этого же дела
 * и что дело завершено. Номер формируется сервисом архивирования.
 */
@Entity
@Table(name = "archive_records")
class ArchiveRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var archiveId: Long? = null

    var caseId: Long = 0
    var verdictId: Long = 0

    /** Архивный номер вида `ARC-2026-000001`, уникален. */
    var archiveNumber: String = ""

    var archivedAt: Instant = Instant.now()

    /** Сотрудник, поместивший дело в архив. */
    var archivedBy: Long = 0

    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    var annotation: String? = null
}

/**
 * Запись журнала аудита (FR-22, NFR-12).
 *
 * Пишется только триггерами; изменить или удалить запись нельзя ни приложением, ни SQL.
 * [oldData] и [newData] — строка объекта до и после изменения в JSON.
 */
@Entity
@Table(name = "audit_log")
class AuditLogEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var auditId: Long? = null

    /** Сотрудник, выполнивший операцию; берётся из настройки `app.employee_id`. */
    var employeeId: Long? = null

    /** Имя таблицы: `criminal_cases`, `evidences`, `hearings` и т.д. */
    var entityName: String = ""

    var entityId: Long? = null

    /** `INSERT`, `UPDATE` или `DELETE`. */
    var actionCode: String = ""

    @JdbcTypeCode(SqlTypes.JSON)
    var oldData: String? = null

    @JdbcTypeCode(SqlTypes.JSON)
    var newData: String? = null

    var createdAt: Instant = Instant.now()
}
