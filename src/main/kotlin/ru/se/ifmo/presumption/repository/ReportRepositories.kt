package ru.se.ifmo.presumption.repository

import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.repository.CrudRepository
import ru.se.ifmo.presumption.domain.entity.ArchiveRecord
import ru.se.ifmo.presumption.domain.entity.AuditLogEntry
import ru.se.ifmo.presumption.domain.entity.Notification
import ru.se.ifmo.presumption.domain.entity.UserNotification
import ru.se.ifmo.presumption.domain.entity.Verdict
import java.time.LocalDate

/** Уведомления о сроках и хранении (таблица этапа 2). */
interface NotificationRepository : JpaRepository<Notification, Long> {

    /** Непрочитанные уведомления сотрудника, свежие сверху. */
    fun findByRecipientEmployeeIdAndReadAtIsNullOrderByCreatedAtDesc(employeeId: Long): List<Notification>

    /** Все уведомления сотрудника постранично. */
    fun findByRecipientEmployeeIdOrderByCreatedAtDesc(employeeId: Long, pageable: Pageable): Page<Notification>

    /** Уже отправлено ли сотруднику уведомление с такой темой о доказательстве — защита от повторов (FR-11). */
    fun existsByEvidenceIdAndRecipientEmployeeIdAndSubject(evidenceId: Long, employeeId: Long, subject: String): Boolean
}

/** Уведомления сотрудникам о заседаниях («Приложение Б» отчёта этапа 1). */
interface UserNotificationRepository : JpaRepository<UserNotification, Long> {

    /** Непрочитанные уведомления сотрудника, свежие сверху. */
    fun findByRecipientEmployeeIdAndReadAtIsNullOrderByCreatedAtDesc(employeeId: Long): List<UserNotification>

    /** Все уведомления сотрудника постранично. */
    fun findByRecipientEmployeeIdOrderByCreatedAtDesc(employeeId: Long, pageable: Pageable): Page<UserNotification>
}

/**
 * Приговоры. Записывает только функция этапа 2 `fn_record_verdict`,
 * поэтому у репозитория одни методы чтения.
 */
interface VerdictRepository : CrudRepository<Verdict, Long> {

    /** Итоговый приговор по делу или `null`, если приговора ещё нет. */
    fun findByCaseIdAndIsFinalTrue(caseId: Long): Verdict?

    /** Приговоры за период — исходные данные статистики (FR-21). */
    fun findByVerdictDateBetweenOrderByVerdictDate(from: LocalDate, to: LocalDate): List<Verdict>
}

/**
 * Архивные карточки завершённых дел. Записывает только функция этапа 2
 * `fn_record_verdict`, поэтому у репозитория одни методы чтения.
 */
interface ArchiveRecordRepository : CrudRepository<ArchiveRecord, Long> {

    /** Архивная запись дела. */
    fun findByCaseId(caseId: Long): ArchiveRecord?

    /** Архивные записи по номерам — чтобы открыть карточку дела из результатов поиска. */
    fun findByArchiveNumberIn(archiveNumbers: Collection<String>): List<ArchiveRecord>
}

/**
 * Журнал аудита. Пишется только триггерами, и записи нельзя изменить —
 * у репозитория только методы чтения.
 */
interface AuditLogRepository : CrudRepository<AuditLogEntry, Long> {

    /** Действия одного сотрудника, свежие сверху. */
    fun findByEmployeeIdOrderByCreatedAtDesc(employeeId: Long, pageable: Pageable): Page<AuditLogEntry>

    /** История одного объекта — например, изменений доказательства в его карточке (FR-09). */
    fun findByEntityNameAndEntityIdOrderByCreatedAtDesc(entityName: String, entityId: Long, pageable: Pageable): Page<AuditLogEntry>

    /** Действия одного сотрудника с одним объектом — история объекта для сотрудника без прав администратора. */
    fun findByEntityNameAndEntityIdAndEmployeeIdOrderByCreatedAtDesc(
        entityName: String,
        entityId: Long,
        employeeId: Long,
        pageable: Pageable,
    ): Page<AuditLogEntry>

    /** Весь журнал, свежие сверху — только для администратора. */
    fun findAllByOrderByCreatedAtDesc(pageable: Pageable): Page<AuditLogEntry>
}
