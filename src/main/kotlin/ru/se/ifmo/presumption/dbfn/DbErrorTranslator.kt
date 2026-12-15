package ru.se.ifmo.presumption.dbfn

import org.springframework.dao.DataAccessResourceFailureException
import org.springframework.dao.DataAccessException
import org.springframework.jdbc.CannotGetJdbcConnectionException
import org.springframework.stereotype.Component
import ru.se.ifmo.presumption.exception.BusinessRuleException
import ru.se.ifmo.presumption.exception.ConflictException
import ru.se.ifmo.presumption.exception.ServiceUnavailableException
import java.sql.SQLException

/**
 * Переводит ошибки СУБД в доменные исключения.
 *
 * Основной способ отказаться от операции в функциях и триггерах этапа 2 — исключение
 * с сообщением на русском («Недопустимый переход статуса дела»). Достаём из исключения
 * Spring код SQLSTATE и возвращаем исключение с тем же текстом правила.
 */
@Component
class DbErrorTranslator {

    /** Выполняет блок и переводит ошибку СУБД, если она возникла. */
    fun <T> translate(block: () -> T): T =
        try {
            block()
        } catch (e: DataAccessException) {
            throw translate(e)
        }

    /** Возвращает доменное исключение для отказа связи и известных SQLSTATE; иначе — исходное. */
    fun translate(e: DataAccessException): RuntimeException {
        if (isConnectionFailure(e)) return ServiceUnavailableException().also { it.initCause(e) } // причина остаётся в цепочке — для журнала
        val sql = generateSequence<Throwable>(e) { it.cause }.filterIsInstance<SQLException>().firstOrNull()
        return when (sql?.sqlState) {
            "P0001" -> BusinessRuleException(cleanMessage(sql))
            "23P01" -> BusinessRuleException(exclusionMessage(sql))
            "23505" -> ConflictException("Запись с такими значениями уже существует")
            "23514", "23502" -> BusinessRuleException("Значения не прошли ограничение целостности: " + cleanMessage(sql))
            else -> e
        }
    }

    /**
     * Признак отказа связи с базой — в отличие от нарушения правила: пул не выдал соединение
     * за отведённое время, СУБД не приняла подключение или оборвала его (класс SQLSTATE 08).
     * Таким исключением отвечает и `DatabaseFailureFilter`, когда база отказала в фильтрах безопасности.
     */
    fun isConnectionFailure(e: DataAccessException): Boolean {
        val chain = generateSequence<Throwable>(e) { it.cause }
        val noConnection = chain.any { it is DataAccessResourceFailureException || it is CannotGetJdbcConnectionException }
        val connectionError = chain.filterIsInstance<SQLException>().firstOrNull()?.sqlState?.startsWith("08") == true
        return noConnection || connectionError
    }

    /** Убирает технический префикс `ERROR:` и оставляет текст правила. */
    private fun cleanMessage(sql: SQLException): String =
        sql.message
            ?.lineSequence()
            ?.map(String::trim)
            ?.firstOrNull(String::isNotEmpty)
            ?.removePrefix("ERROR:")
            ?.trim()
            ?: "Операция отклонена базой данных"

    /**
     * Текст правила для нарушения ограничения расписания (SQLSTATE 23P01).
     * СУБД называет ограничение в сообщении; по имени понятно, кто занят — судья или зал.
     */
    private fun exclusionMessage(sql: SQLException): String =
        EXCLUSION_RULES.entries.firstOrNull { sql.message?.contains("\"${it.key}\"") == true }?.value
            ?: "Запись пересекается с уже существующей"

    companion object {
        /** Ограничения этапа 2 вида EXCLUDE и понятные тексты для них. */
        private val EXCLUSION_RULES = mapOf(
            "ex_hearing_judge_time" to "Судья уже занят в указанное время",
            "ex_hearing_room_time" to "Зал уже занят в указанное время",
        )
    }
}
