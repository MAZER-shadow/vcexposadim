package ru.se.ifmo.presumption.domain.entity

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import ru.se.ifmo.presumption.domain.enums.AdmissibilityStatus
import java.time.Instant
import java.time.LocalDate

/**
 * Доказательство: физический объект или цифровой материал, зарегистрированный по делу.
 *
 * Текущий держатель и место хранения хранятся здесь для быстрого отображения карточки;
 * полная история передач — в [EvidenceTransfer]. Передачу выполняет функция этапа 2
 * `fn_transfer_evidence`, триггеры проверяют держателя и обновляют эти поля.
 */
@Entity
@Table(name = "evidences")
class Evidence {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var evidenceId: Long? = null

    var caseId: Long = 0
    var evidenceTypeId: Long = 0

    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    var description: String = ""

    /** Когда доказательство получено. */
    var receivedAt: Instant = Instant.now()

    /** Сотрудник, зарегистрировавший доказательство. */
    var registeredBy: Long = 0

    /** Текущий держатель. Только он может передать доказательство дальше (FR-08). */
    var currentCustodianId: Long = 0

    /** Текущее место хранения. */
    var currentLocation: String = ""

    /** Статус допуска к делу (FR-09). */
    var admissibilityStatus: AdmissibilityStatus = AdmissibilityStatus.UNDER_REVIEW

    /** Основание текущего статуса допуска (FR-09). */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    var admissibilityReason: String? = null

    var statusUpdatedAt: Instant = Instant.now()

    /** Срок хранения; за 3 дня до него держатель получает напоминание (FR-11). */
    var storageExpiresAt: LocalDate? = null

    /** Когда зарегистрирована утеря; `null` — доказательство не утеряно (FR-11). */
    var lostAt: Instant? = null

    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    var lossNote: String? = null

    /** Сотрудник, зарегистрировавший утерю. */
    var lossRegisteredBy: Long? = null
}

/** Метаданные файла, прикреплённого к доказательству. Сам файл лежит в хранилище (FR-10). */
@Entity
@Table(name = "evidence_files")
class EvidenceFile {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var evidenceFileId: Long? = null

    var evidenceId: Long = 0

    /** Имя файла, которое указал пользователь. */
    var originalName: String = ""

    /** Путь к файлу внутри хранилища, уникален. */
    var storagePath: String = ""

    var mimeType: String = ""
    var sizeBytes: Long = 0

    /** Контрольная сумма содержимого. */
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(length = 64)
    var checksumSha256: String? = null

    var uploadedBy: Long = 0
    var uploadedAt: Instant = Instant.now()
}

/**
 * Одна операция передачи доказательства — звено цепочки владения.
 *
 * Записывается только функцией этапа 2 `fn_transfer_evidence`; предыдущие записи
 * нельзя изменить или удалить (триггер `protect_transfer_history`).
 */
@Entity
@Table(name = "evidence_transfers")
class EvidenceTransfer {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var transferId: Long? = null

    var evidenceId: Long = 0
    var fromEmployeeId: Long = 0
    var toEmployeeId: Long = 0
    var fromLocation: String = ""
    var toLocation: String = ""
    var transferredAt: Instant = Instant.now()

    /** Когда получатель подтвердил приём; `null` — ещё не подтвердил. */
    var acceptedAt: Instant? = null

    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    var note: String? = null
}
