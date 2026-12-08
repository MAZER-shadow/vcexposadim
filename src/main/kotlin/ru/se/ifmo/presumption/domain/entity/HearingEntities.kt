package ru.se.ifmo.presumption.domain.entity

import jakarta.persistence.Column
import jakarta.persistence.Embeddable
import jakarta.persistence.EmbeddedId
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import ru.se.ifmo.presumption.domain.enums.AttendanceStatus
import ru.se.ifmo.presumption.domain.enums.HearingStatus
import java.io.Serializable
import java.time.Instant

/** Зал или помещение для проведения заседания (справочник). */
@Entity
@Table(name = "courtrooms")
class Courtroom {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var courtroomId: Long? = null

    var name: String = ""
    var location: String? = null
    var capacity: Int = 20

    /** В неактивный зал заседания не назначаются. */
    var isActive: Boolean = true
}

/**
 * Судебное заседание.
 *
 * Пересечения по одному судье или залу отклоняют ограничения этапа 2 `ex_hearing_judge_time`
 * и `ex_hearing_room_time` (EXCLUDE); отменённое заседание (`status` = `CANCELLED`) освобождает слот.
 */
@Entity
@Table(name = "hearings")
class Hearing {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var hearingId: Long? = null

    var caseId: Long = 0

    /** Судья заседания. */
    var judgeId: Long = 0
    var courtroomId: Long = 0

    var startsAt: Instant = Instant.now()
    var endsAt: Instant = Instant.now()

    var status: HearingStatus = HearingStatus.SCHEDULED

    /** Краткий итог, фиксируется после проведения (FR-18). */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    var resultSummary: String? = null

    /** Сотрудник, создавший заседание. */
    var createdBy: Long = 0
    var createdAt: Instant = Instant.now()
}

/** Составной ключ связи «заседание — участник». */
@Embeddable
data class HearingParticipantId(
    var hearingId: Long = 0,
    var personId: Long = 0,
) : Serializable

/**
 * Участник заседания: лицо, вызванное на заседание, и его явка (FR-17).
 *
 * Статус явки и прочтение уведомления — разные состояния: прочтение уведомления
 * не означает подтверждения явки.
 */
@Entity
@Table(name = "hearing_participants")
class HearingParticipant {

    @EmbeddedId
    var id: HearingParticipantId = HearingParticipantId()

    var attendanceStatus: AttendanceStatus = AttendanceStatus.PENDING

    /** Нужно ли уведомить участника о заседании. */
    var notificationRequired: Boolean = true

    /** Когда уведомление отправлено. */
    var notifiedAt: Instant? = null

    /** Когда получен ответ о явке. */
    var responseAt: Instant? = null

    /** Сотрудник, внёсший ответ о явке. */
    var updatedBy: Long? = null
}

/** Метаданные документа заседания. Сам файл лежит в хранилище (FR-18). */
@Entity
@Table(name = "hearing_documents")
class HearingDocument {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var hearingDocumentId: Long? = null

    var hearingId: Long = 0

    var originalName: String = ""

    /** Путь к файлу внутри хранилища, уникален. */
    var storagePath: String = ""

    var mimeType: String = ""
    var sizeBytes: Long = 0

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(length = 64)
    var checksumSha256: String? = null

    var uploadedBy: Long = 0
    var uploadedAt: Instant = Instant.now()
}

/**
 * Одно изменение заседания: создание, перенос или отмена.
 *
 * Нужна, чтобы одно и то же изменение не создало адресату два уведомления:
 * на неё ссылается `user_notification` с уникальной парой «получатель — событие».
 */
@Entity
@Table(name = "hearing_history")
class HearingHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var hearingHistoryId: Long? = null

    var hearingId: Long = 0

    /** `HEARING_CREATED`, `HEARING_RESCHEDULED`, `HEARING_CANCELLED`. */
    var eventType: String = ""

    var changedBy: Long? = null
    var changedAt: Instant = Instant.now()
}
