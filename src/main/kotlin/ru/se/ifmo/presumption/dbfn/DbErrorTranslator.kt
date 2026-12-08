package ru.se.ifmo.presumption.dbfn

import org.springframework.dao.DataAccessException
import org.springframework.stereotype.Component
import ru.se.ifmo.presumption.exception.BusinessRuleException
import ru.se.ifmo.presumption.exception.ConflictException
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

    /** Возвращает доменное исключение для известных SQLSTATE; иначе — исходное. */
    fun translate(e: DataAccessException): RuntimeException {
        val sql = generateSequence<Throwable>(e) { it.cause }.filterIsInstance<SQLException>().firstOrNull()
        return when (sql?.sqlState) {
            "P0001" -> BusinessRuleException(cleanMessage(sql))
            "23P01" -> BusinessRuleException(exclusionMessage(sql))
            "23505" -> ConflictException("Запись с такими значениями уже существует")
            "23514", "23502" -> BusinessRuleException("Значения не прошли ограничение целостности: " + cleanMessage(sql))
            else -> e
        }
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
