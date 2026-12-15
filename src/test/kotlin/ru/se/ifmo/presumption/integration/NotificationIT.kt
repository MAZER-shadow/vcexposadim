package ru.se.ifmo.presumption.integration

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import ru.se.ifmo.presumption.domain.entity.Notification
import ru.se.ifmo.presumption.domain.enums.DeliveryStatus
import ru.se.ifmo.presumption.domain.enums.RoleCode
import ru.se.ifmo.presumption.exception.NotFoundException
import ru.se.ifmo.presumption.repository.NotificationRepository
import ru.se.ifmo.presumption.service.NotificationService
import java.time.Instant

/** Прочтение напоминания о сроке или хранении: база не позволяет времени прочтения опережать время создания. */
class NotificationIT : ScenarioTest() {

    @Autowired
    lateinit var notifications: NotificationService

    @Autowired
    lateinit var alerts: NotificationRepository

    @Test
    fun reminderCanBeReadRightAfterItArrivesWhenDatabaseClockIsAhead() {
        val investigator = fixtures.newEmployee(setOf(RoleCode.INVESTIGATOR))
        val employeeId = fixtures.employeeId(investigator)
        // время создания у напоминаний ставит база (процедура этапа 2); здесь её часы на минуту впереди часов приложения
        val arrived = alerts.save(
            Notification().also {
                it.recipientEmployeeId = employeeId
                it.subject = "Приближается процессуальный срок"
                it.body = "Подготовить материалы"
                it.createdAt = Instant.now().plusSeconds(60)
            },
        )
        assertEquals(1L, asEmployee(investigator) { notifications.unreadAlertCount() })

        // прочтение сразу по приходе: раньше ограничение sent_at >= created_at отклоняло его
        asEmployee(investigator) { notifications.markAlertRead(arrived.notificationId!!) }

        val read = alerts.findById(arrived.notificationId!!).orElseThrow()
        assertEquals(read.createdAt, read.readAt, "время прочтения — не раньше времени создания")
        assertEquals(read.createdAt, read.sentAt, "при первом прочтении ставится и время отправки")
        assertEquals(DeliveryStatus.READ, read.deliveryStatus)
        assertEquals(0L, asEmployee(investigator) { notifications.unreadAlertCount() }, "счётчик непрочитанных уменьшился")

        // чужое напоминание не читается: для другого сотрудника его как будто нет
        val other = fixtures.newEmployee(setOf(RoleCode.INVESTIGATOR))
        asEmployee(other) {
            assertThrows(NotFoundException::class.java) { notifications.markAlertRead(arrived.notificationId!!) }
        }
    }
}
