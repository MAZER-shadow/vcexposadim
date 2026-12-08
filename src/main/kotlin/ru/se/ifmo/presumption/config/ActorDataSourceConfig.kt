package ru.se.ifmo.presumption.config

import org.springframework.beans.factory.config.BeanPostProcessor
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.jdbc.datasource.DelegatingDataSource
import ru.se.ifmo.presumption.security.CurrentEmployee
import java.sql.Connection
import java.sql.SQLException
import javax.sql.DataSource

/**
 * Обёртка над источником данных: каждое соединение сразу получает идентификатор сотрудника.
 *
 * Триггеры аудита и истории статусов берут актёра из настройки соединения `app.employee_id`.
 * Настройка выставляется при каждом получении соединения из пула, поэтому забыть её нельзя,
 * и она действует и для JPA, и для вызовов функций этапа 2. Без неё в `audit_log.employee_id`
 * оказался бы пусто и нарушился бы FR-22.
 */
class ActorAwareDataSource(
    target: DataSource,
    private val actorId: () -> Long?,
) : DelegatingDataSource(target) {

    /** Признак «в этом потоке сейчас определяется актёр» — защита от повторного входа. */
    private val resolvingActor = ThreadLocal.withInitial { false }

    /** Отдаёт соединение из пула с уже проставленным актёром. */
    override fun getConnection(): Connection {
        val actor = currentActor()
        return obtainTargetDataSource().connection.also { it.setActor(actor) }
    }

    /** То же для соединения с явными учётными данными. */
    override fun getConnection(username: String, password: String): Connection {
        val actor = currentActor()
        return obtainTargetDataSource().getConnection(username, password).also { it.setActor(actor) }
    }

    /**
     * Идентификатор сотрудника для следующего соединения: число или пустая строка для системы.
     *
     * Актёр берётся из контекста безопасности, а тот при первом обращении за запрос
     * сам читается из базы, то есть берёт соединение. Поэтому актёр определяется
     * ДО того, как соединение взято из пула: иначе поток держал бы одно соединение
     * и ждал второе, и десять одновременных запросов взаимно блокировали бы весь пул.
     * Соединение, нужное самому поиску актёра, идёт без привязки: для чтения она не нужна.
     */
    private fun currentActor(): String {
        if (resolvingActor.get()) {
            return ""
        }
        resolvingActor.set(true)
        try {
            return actorId()?.toString() ?: ""
        } finally {
            resolvingActor.set(false)
        }
    }

    /**
     * Прописывает актёра в сессии соединения. Если не удалось — соединение возвращается в пул:
     * его ещё никто не получил, и кроме этой функции закрыть его некому.
     */
    private fun Connection.setActor(actor: String) {
        try {
            prepareStatement("SELECT set_config('app.employee_id', ?, false)").use { statement ->
                statement.setString(1, actor)
                statement.execute()
            }
        } catch (e: SQLException) {
            runCatching { close() }
            throw IllegalStateException("Не удалось передать сотрудника в соединение с базы", e)
        }
    }
}

/**
 * Подменяет источник данных приложения на [ActorAwareDataSource].
 *
 * Обёртка надёжнее, чем свой источник данных: Spring Boot сам создаёт пул соединений
 * с учётом настроек окружения и тестовых контейнеров, а мы лишь добавляем один вызов.
 */
@Configuration(proxyBeanMethods = false)
class ActorDataSourceConfig {

    @Bean
    /** Заменяет источник данных приложения на обёртку с пробросом актёра. */
    fun actorAwareDataSourcePostProcessor(currentEmployee: CurrentEmployee): BeanPostProcessor =
        object : BeanPostProcessor {
            /** Оборачивает каждый источник данных после его инициализации. */
            override fun postProcessAfterInitialization(bean: Any, beanName: String): Any? =
                if (bean is DataSource && bean !is ActorAwareDataSource) {
                    ActorAwareDataSource(bean) { currentEmployee.idOrNull() }
                } else {
                    bean
                }
        }
}
