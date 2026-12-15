package ru.se.ifmo.presumption.service

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import ru.se.ifmo.presumption.dbfn.NotificationSignalRepository
import ru.se.ifmo.presumption.domain.entity.Hearing
import ru.se.ifmo.presumption.domain.entity.HearingHistory
import ru.se.ifmo.presumption.domain.entity.Notification
import ru.se.ifmo.presumption.domain.entity.UserNotification
import ru.se.ifmo.presumption.domain.enums.DeliveryStatus
import ru.se.ifmo.presumption.dto.AlertView
import ru.se.ifmo.presumption.dto.NotificationView
import ru.se.ifmo.presumption.dto.PageRequest
import ru.se.ifmo.presumption.dto.PageResponse
import ru.se.ifmo.presumption.dto.toResponse
import ru.se.ifmo.presumption.exception.NotFoundException
import ru.se.ifmo.presumption.repository.NotificationRepository
import ru.se.ifmo.presumption.repository.ProsecutorAssignmentRepository
import ru.se.ifmo.presumption.repository.UserNotificationRepository
import ru.se.ifmo.presumption.security.CurrentEmployee
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Уведомления сотрудникам.
 *
 * Два хранилища, как в отчётах:
 *  - `user_notification` — о событиях заседаний («Приложение Б» отчёта этапа 1);
 *    после вставки отправляется сигнал `pg_notify`, и интерфейс обновляется мгновенно;
 *  - `notifications` — о контрольных сроках и хранении доказательств (этап 2).
 * Прочтение уведомления и явка участника — разные состояния.
 */
@Service
class NotificationService(
    private val userNotifications: UserNotificationRepository,
    private val alerts: NotificationRepository,
    private val signal: NotificationSignalRepository,
    private val cases: CaseService,
    private val assignments: ProsecutorAssignmentRepository,
    private val current: CurrentEmployee,
) {

    /** Уведомления текущего сотрудника о заседаниях; можно только непрочитанные. Оба списка постраничные. */
    @Transactional(readOnly = true)
    fun myNotifications(unreadOnly: Boolean, paging: PageRequest): PageResponse<NotificationView> {
        val me = current.requireId()
        val page = if (unreadOnly) {
            userNotifications.findByRecipientEmployeeIdAndReadAtIsNullOrderByCreatedAtDescIdDesc(me, paging.toPageable())
        } else {
            userNotifications.findByRecipientEmployeeIdOrderByCreatedAtDescIdDesc(me, paging.toPageable())
        }
        return page.toResponse(::toNotificationView)
    }

    /** Отмечает уведомление о заседании прочитанным — только своё. */
    @Transactional
    fun markNotificationRead(id: Long) {
        val notification = userNotifications.findById(id).orElse(null) ?: throw NotFoundException("Уведомление не найдено")
        if (notification.recipientEmployeeId != current.requireId()) throw NotFoundException("Уведомление не найдено")
        if (notification.readAt == null) {
            notification.readAt = Instant.now()
            userNotifications.save(notification)
        }
    }

    /** Уведомления текущего сотрудника о сроках и хранении; можно только непрочитанные. Оба списка постраничные. */
    @Transactional(readOnly = true)
    fun myAlerts(unreadOnly: Boolean, paging: PageRequest): PageResponse<AlertView> {
        val me = current.requireId()
        val page = if (unreadOnly) {
            alerts.findByRecipientEmployeeIdAndReadAtIsNullOrderByCreatedAtDescNotificationIdDesc(me, paging.toPageable())
        } else {
            alerts.findByRecipientEmployeeIdOrderByCreatedAtDescNotificationIdDesc(me, paging.toPageable())
        }
        return page.toResponse(::toAlertView)
    }

    /** Отмечает уведомление о сроке или хранении прочитанным — только своё. */
    @Transactional
    fun markAlertRead(id: Long) {
        val alert = alerts.findById(id).orElse(null) ?: throw NotFoundException("Уведомление не найдено")
        if (alert.recipientEmployeeId != current.requireId()) throw NotFoundException("Уведомление не найдено")
        if (alert.readAt == null) {
            // Ограничение базы: read_at не раньше sent_at, а sent_at — не раньше created_at; при первом прочтении ставим оба времени.
            // created_at ставит база своими часами: если часы приложения отстают, берём время создания —
            // иначе прочтение сразу после прихода уведомления отклонило бы ограничение
            val now = Instant.now()
            val moment = if (now.isBefore(alert.createdAt)) alert.createdAt else now
            if (alert.sentAt == null) alert.sentAt = moment
            alert.readAt = moment
            alert.deliveryStatus = DeliveryStatus.READ
            alerts.save(alert)
        }
    }

    /**
     * Создаёт уведомления о событии заседания («Приложение Б»): по записи на каждого
     * сотрудника-адресата и сигнал с идентификатором записи. Вызывается в той же транзакции,
     * что и изменение заседания: если транзакция откатится, уведомления тоже исчезнут.
     *
     * Адресаты — сотрудники: судья, секретарь, следователь дела и действующий прокурор.
     */
    @Transactional
    fun notifyHearingEvent(hearing: Hearing, history: HearingHistory, eventType: String, message: String) {
        val case = cases.getEntity(hearing.caseId)
        val recipients = buildSet {
            add(hearing.judgeId)
            add(hearing.createdBy)
            add(case.investigatorId)
            assignments.findByCaseIdAndEndedAtIsNull(hearing.caseId)?.let { add(it.prosecutorId) }
        }
        val hearingId = hearing.hearingId ?: return
        val historyId = history.hearingHistoryId ?: return

        recipients.forEach { employeeId ->
            val saved = userNotifications.save(
                UserNotification().also {
                    it.recipientEmployeeId = employeeId
                    it.hearingId = hearingId
                    it.hearingHistoryId = historyId
                    it.eventType = eventType
                    it.message = message
                },
            )
            signal.publish(saved.id.toString())
        }
    }

    /** Число непрочитанных уведомлений обоих видов — для значка в интерфейсе. */
    @Transactional(readOnly = true)
    fun unreadCount(): Long = unreadNotificationCount() + unreadAlertCount()

    /** Число непрочитанных уведомлений о заседаниях. */
    @Transactional(readOnly = true)
    fun unreadNotificationCount(): Long = userNotifications.countByRecipientEmployeeIdAndReadAtIsNull(current.requireId())

    /** Число непрочитанных уведомлений о сроках и хранении — для показателя на рабочем столе. */
    @Transactional(readOnly = true)
    fun unreadAlertCount(): Long = alerts.countByRecipientEmployeeIdAndReadAtIsNull(current.requireId())

    private fun toNotificationView(n: UserNotification) = NotificationView(
        id = n.id!!,
        hearingId = n.hearingId,
        eventType = n.eventType,
        message = n.message,
        createdAt = n.createdAt,
        read = n.readAt != null,
    )

    private fun toAlertView(n: Notification): AlertView {
        val kind = when {
            n.evidenceId != null -> KIND_EVIDENCE
            n.deadlineId != null -> KIND_DEADLINE
            else -> KIND_HEARING
        }
        return AlertView(
            id = n.notificationId!!,
            kind = kind,
            subject = n.subject,
            body = n.body,
            createdAt = n.createdAt,
            relatedId = n.evidenceId ?: n.deadlineId ?: n.hearingId,
            read = n.readAt != null,
        )
    }

    companion object {
        const val KIND_EVIDENCE = "EVIDENCE"
        const val KIND_DEADLINE = "DEADLINE"
        const val KIND_HEARING = "HEARING"

        /** Время заседания для текста уведомления. */
        val HEARING_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.systemDefault())
    }
}
