package ru.se.ifmo.presumption.domain.entity

import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import ru.se.ifmo.presumption.domain.enums.DeliveryStatus
import ru.se.ifmo.presumption.domain.enums.NotificationChannel
import java.time.Instant

/**
 * Уведомление о сроках и хранении (таблица этапа 2).
 *
 * Получатель — либо сотрудник, либо лицо-участник, ровно один из них.
 * Здесь оказываются напоминания по контрольным срокам (процедура этапа 2) и уведомления
 * об утере и сроке хранения доказательств.
 */
@Entity
@Table(name = "notifications")
class Notification {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var notificationId: Long? = null

    var hearingId: Long? = null

    /** Контрольный срок, к которому относится уведомление. */
    var deadlineId: Long? = null

    /** Доказательство, к которому относится уведомление о хранении или утере (FR-11). */
    var evidenceId: Long? = null

    var recipientPersonId: Long? = null
    var recipientEmployeeId: Long? = null

    var subject: String = ""

    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    var body: String = ""

    var channel: NotificationChannel = NotificationChannel.IN_APP
    var deliveryStatus: DeliveryStatus = DeliveryStatus.CREATED

    var createdAt: Instant = Instant.now()
    var sentAt: Instant? = null

    /** Когда прочтено; `null` — ещё не прочитано. */
    var readAt: Instant? = null
}

/**
 * Уведомление сотруднику о событии заседания («Приложение Б» отчёта этапа 1).
 *
 * Это постоянное хранилище: сигнал `pg_notify` передаёт только идентификатор записи,
 * поэтому потеря сигнала не означает потери уведомления.
 */
@Entity
@Table(name = "user_notification")
class UserNotification {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null

    var recipientEmployeeId: Long = 0
    var hearingId: Long = 0

    /** Событие, о котором сообщает уведомление; защищает от дублей. */
    var hearingHistoryId: Long = 0

    /** `HEARING_CREATED`, `HEARING_RESCHEDULED`, `HEARING_CANCELLED`. */
    var eventType: String = ""

    var message: String = ""
    var createdAt: Instant = Instant.now()

    /** Когда прочтено; `null` — ещё не прочитано. */
    var readAt: Instant? = null
}
