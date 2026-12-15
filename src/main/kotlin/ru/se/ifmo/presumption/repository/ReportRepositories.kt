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

    /** Непрочитанные уведомления сотрудника постранично, свежие сверху. */
    fun findByRecipientEmployeeIdAndReadAtIsNullOrderByCreatedAtDescNotificationIdDesc(employeeId: Long, pageable: Pageable): Page<Notification>

    /** Все уведомления сотрудника постранично, свежие сверху. */
    fun findByRecipientEmployeeIdOrderByCreatedAtDescNotificationIdDesc(employeeId: Long, pageable: Pageable): Page<Notification>

    /** Число непрочитанных уведомлений сотрудника — для счётчика в интерфейсе. */
    fun countByRecipientEmployeeIdAndReadAtIsNull(employeeId: Long): Long

    /** Уже отправлено ли сотруднику уведомление с такой темой о доказательстве — защита от повторов (FR-11). */
    fun existsByEvidenceIdAndRecipientEmployeeIdAndSubject(evidenceId: Long, employeeId: Long, subject: String): Boolean
}

/** Уведомления сотрудникам о заседаниях («Приложение Б» отчёта этапа 1). */
interface UserNotificationRepository : JpaRepository<UserNotification, Long> {

    /** Непрочитанные уведомления сотрудника постранично, свежие сверху. */
    fun findByRecipientEmployeeIdAndReadAtIsNullOrderByCreatedAtDescIdDesc(employeeId: Long, pageable: Pageable): Page<UserNotification>

    /** Все уведомления сотрудника постранично, свежие сверху. */
    fun findByRecipientEmployeeIdOrderByCreatedAtDescIdDesc(employeeId: Long, pageable: Pageable): Page<UserNotification>

    /** Число непрочитанных уведомлений сотрудника — для счётчика в интерфейсе. */
    fun countByRecipientEmployeeIdAndReadAtIsNull(employeeId: Long): Long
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
}

/**
 * Журнал аудита. Пишется только триггерами, и записи нельзя изменить —
 * у репозитория только методы чтения.
 *
 * Везде второй ключ сортировки — идентификатор записи: у строк одной транзакции
 * время создания совпадает, и без него страница могла бы повторить или потерять строку.
 */
interface AuditLogRepository : CrudRepository<AuditLogEntry, Long> {

    /** Действия одного сотрудника, свежие сверху. */
    fun findByEmployeeIdOrderByCreatedAtDescAuditIdDesc(employeeId: Long, pageable: Pageable): Page<AuditLogEntry>

    /** История одного объекта — например, изменений доказательства в его карточке (FR-09). */
    fun findByEntityNameAndEntityIdOrderByCreatedAtDescAuditIdDesc(entityName: String, entityId: Long, pageable: Pageable): Page<AuditLogEntry>

    /** Действия одного сотрудника с одним объектом — история объекта для сотрудника без прав администратора. */
    fun findByEntityNameAndEntityIdAndEmployeeIdOrderByCreatedAtDescAuditIdDesc(
        entityName: String,
        entityId: Long,
        employeeId: Long,
        pageable: Pageable,
    ): Page<AuditLogEntry>

    /** Весь журнал, свежие сверху — только для администратора. */
    fun findAllByOrderByCreatedAtDescAuditIdDesc(pageable: Pageable): Page<AuditLogEntry>
}
