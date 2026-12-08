package ru.se.ifmo.presumption.realtime

import com.zaxxer.hikari.HikariDataSource
import org.postgresql.PGConnection
import org.slf4j.LoggerFactory
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component
import java.sql.DriverManager
import javax.sql.DataSource
import kotlin.concurrent.thread

/**
 * Подписка на канал уведомлений `presumption_notifications` («Приложение Б», Б.4).
 *
 * Открывает выделенное долгоживущее соединение и выполняет `LISTEN`. Его нельзя брать
 * из пула: подписка принадлежит конкретной сессии PostgreSQL и исчезает при её завершении.
 * По сигналу слушатель читает адресата из базы и передаёт событие в SSE-соединения
 * этого сотрудника. В канале передаётся только идентификатор записи, без текста дела.
 *
 * После обрыва соединение открывается заново; уведомления при этом не теряются,
 * потому что остаются в таблице `user_notification`.
 */
@Component
@ConditionalOnProperty(prefix = "app.realtime", name = ["enabled"], havingValue = "true", matchIfMissing = true)
class NotificationListener(
    private val dataSource: DataSource,
    private val registry: SseEmitterRegistry,
) : ApplicationRunner {

    private val log = LoggerFactory.getLogger(javaClass)

    /** Запускает слушатель в отдельном фоновом потоке. */
    override fun run(args: ApplicationArguments) {
        thread(isDaemon = true, name = "notification-listener") { listenForever() }
    }

    private fun listenForever() {
        while (true) {
            try {
                listenOnce()
            } catch (e: Exception) {
                log.warn("Соединение с каналом уведомлений потеряно ({}). Переподключение через 5 секунд", e.message)
                Thread.sleep(RECONNECT_DELAY_MS)
            }
        }
    }

    private fun listenOnce() {
        val pool = dataSource.unwrap(HikariDataSource::class.java)
        DriverManager.getConnection(pool.jdbcUrl, pool.username, pool.password).use { connection ->
            connection.createStatement().use { it.execute("LISTEN $CHANNEL") }
            log.info("Подписка на канал «$CHANNEL» установлена")

            val pg = connection.unwrap(PGConnection::class.java)
            while (true) {
                // Блокирует до 30 секунд или до появления событий
                val notifications = pg.getNotifications(POLL_TIMEOUT_MS) ?: continue
                notifications.forEach { deliver(connection, it.parameter) }
            }
        }
    }

    /** Читает адресата по идентификатору записи и отправляет событие в его SSE-соединения. */
    private fun deliver(connection: java.sql.Connection, payload: String) {
        val id = payload.trim().toLongOrNull() ?: return
        connection.prepareStatement("select recipient_employee_id from user_notification where id = ?").use { statement ->
            statement.setLong(1, id)
            statement.executeQuery().use { rows ->
                if (rows.next()) registry.send(rows.getLong(1), EVENT_NAME, id)
            }
        }
    }

    companion object {
        const val CHANNEL = "presumption_notifications"
        const val EVENT_NAME = "notification"
        private const val POLL_TIMEOUT_MS = 30_000
        private const val RECONNECT_DELAY_MS = 5_000L
    }
}
