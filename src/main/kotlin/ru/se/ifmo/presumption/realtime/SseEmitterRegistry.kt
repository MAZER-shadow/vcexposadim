package ru.se.ifmo.presumption.realtime

import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * SSE-соединения сотрудников («Приложение Б» отчёта этапа 1).
 *
 * Браузер открывает поток `GET /api/notifications/stream`; сервер запоминает соединение
 * по сотруднику и отправляет ему события по мере поступления. После переподключения
 * браузер заново читает непрочитанные уведомления через REST, поэтому потеря соединения
 * ничего не теряет.
 */
@Component
class SseEmitterRegistry {

    private val log = LoggerFactory.getLogger(javaClass)
    private val emitters = ConcurrentHashMap<Long, MutableSet<SseEmitter>>()

    /** Открывает поток для сотрудника без таймаута и запоминает его. */
    fun register(employeeId: Long): SseEmitter {
        val emitter = SseEmitter(0L)
        emitters.computeIfAbsent(employeeId) { ConcurrentHashMap.newKeySet() }.add(emitter)
        val remove = Runnable { emitters[employeeId]?.remove(emitter) }
        emitter.onCompletion(remove)
        emitter.onTimeout(remove)
        emitter.onError { remove.run() }
        return emitter
    }

    /** Отправляет событие всем открытым соединениям сотрудника. */
    fun send(employeeId: Long, eventName: String, data: Any) {
        emitters[employeeId]?.forEach { it.deliver(SseEmitter.event().name(eventName).data(data)) }
    }

    /** Комментарий-«пинг» всем соединениям, чтобы прокси и балансировщики не закрывали простой. */
    @Scheduled(fixedRate = 30_000)
    fun heartbeat() {
        emitters.values.flatten().forEach { it.deliver(SseEmitter.event().comment("ping")) }
        if (!emitters.isEmpty()) log.debug("SSE: активных сотрудников — {}", emitters.size)
    }

    /**
     * Отправляет событие в соединение. Оборванное соединение закрывается и забывается:
     * ошибка одного соединения не должна прерывать рассылку по остальным.
     */
    private fun SseEmitter.deliver(event: SseEmitter.SseEventBuilder) {
        try {
            send(event)
        } catch (broken: IOException) {
            // соединение разорвано — убираем его; браузер переподключится сам
            forget()
            // контейнер мог закрыть асинхронный запрос раньше нас — тогда закрыть его сами уже нельзя
            runCatching { completeWithError(broken) }
        } catch (alreadyClosed: IllegalStateException) {
            // после ошибки соединения контейнер уже завершил запрос — осталось только забыть его
            forget()
        }
    }

    /** Убирает соединение из реестра: событие по нему больше не отправится. */
    private fun SseEmitter.forget() {
        emitters.values.forEach { it.remove(this) }
    }

    /** Число сотрудников с открытым потоком. */
    fun connectedEmployees(): Int = emitters.count { it.value.isNotEmpty() }
}
