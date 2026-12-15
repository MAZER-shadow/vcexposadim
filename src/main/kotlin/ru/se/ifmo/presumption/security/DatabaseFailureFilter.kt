package ru.se.ifmo.presumption.security

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.slf4j.LoggerFactory
import org.springframework.dao.DataAccessException
import org.springframework.web.filter.OncePerRequestFilter
import ru.se.ifmo.presumption.dbfn.DbErrorTranslator
import ru.se.ifmo.presumption.exception.ServiceUnavailableException

/**
 * Отвечает JSON 503, когда база данных недоступна во время запроса к API.
 *
 * Сотрудник и его роли читаются из базы в фильтрах безопасности — раньше контроллера,
 * где ошибки оформляет `ApiExceptionHandler`. Без этого фильтра исключение уходит из цепочки
 * фильтров в Tomcat: клиент получает HTML-страницу с кодом 500, а повторная обработка ошибки
 * второй раз проходит через те же фильтры и второй раз ждёт соединения. Фильтр стоит раньше
 * цепочки безопасности (регистрация — в `SecurityConfig`) и ловит исключение с первого раза.
 * Ошибки, дошедшие до сервисов, переводит `DbErrorTranslator`: выходит тот же ответ 503.
 */
class DatabaseFailureFilter(private val dbErrors: DbErrorTranslator) : OncePerRequestFilter() {

    private val log = LoggerFactory.getLogger(javaClass)

    /** Пропускает запрос дальше; отказ базы превращает в JSON 503, остальные исключения не трогает. */
    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain) {
        try {
            chain.doFilter(request, response)
        } catch (e: RuntimeException) {
            val failure = generateSequence<Throwable>(e) { it.cause }.filterIsInstance<DataAccessException>().firstOrNull()
            if (failure == null || !dbErrors.isConnectionFailure(failure)) throw e
            writeUnavailable(request, response, e)
        }
    }

    /**
     * Пишет 503 и причину в журнал; уже начатый ответ не переписывает.
     *
     * Запись одна на запрос и без трассировки: во время аварии причина у всех запросов одна,
     * а трассировка занимала бы сотни строк на каждый запрос.
     */
    private fun writeUnavailable(request: HttpServletRequest, response: HttpServletResponse, e: RuntimeException) {
        if (response.isCommitted) throw e
        val rootCause = generateSequence<Throwable>(e) { it.cause }.last()
        // причина передаётся строкой: объект исключения SLF4J печатал бы с трассировкой
        log.error("База данных недоступна при обработке {} {}: {} — причина: {}", request.method, request.requestURI, e.message, rootCause.toString())
        write(response, HttpServletResponse.SC_SERVICE_UNAVAILABLE, ServiceUnavailableException())
    }
}
