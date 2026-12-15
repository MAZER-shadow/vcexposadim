package ru.se.ifmo.presumption.unit

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.dao.DataAccessResourceFailureException
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.jdbc.CannotGetJdbcConnectionException
import ru.se.ifmo.presumption.dbfn.DbErrorTranslator
import ru.se.ifmo.presumption.exception.BusinessRuleException
import ru.se.ifmo.presumption.exception.ServiceUnavailableException
import java.sql.SQLException

/** Переводчик ошибок СУБД: отказ связи отличается от нарушения правила — без базы. */
class DbErrorTranslatorTest {

    private val translator = DbErrorTranslator()

    @Test
    fun noConnectionBecomesServiceUnavailable() {
        val failure = DataAccessResourceFailureException("Unable to acquire JDBC Connection", SQLException("Connection refused", "08001"))

        val translated = translator.translate(failure)

        assertTrue(translated is ServiceUnavailableException, "переведено в ${translated.javaClass.simpleName}")
        val unavailable = translated as ServiceUnavailableException
        assertEquals("SERVICE_UNAVAILABLE", unavailable.errorCode)
        assertFalse(unavailable.message.orEmpty().contains("JDBC"), "технические подробности клиенту не уходят")
        assertTrue(translator.isConnectionFailure(failure))
        assertTrue(unavailable.cause === failure, "исходная ошибка остаётся причиной — по ней журнал называет настоящую неисправность")
    }

    @Test
    fun connectionErrorInsideOtherExceptionsIsRecognized() {
        // Пул не выдал соединение, а проверка пароля успела обернуть ошибку в свою — ищем причину по цепочке
        val failure = DataAccessResourceFailureException("снаружи", IllegalStateException("обёртка", CannotGetJdbcConnectionException("Unable to acquire JDBC Connection")))

        assertTrue(translator.isConnectionFailure(failure))
    }

    @Test
    fun connectionClosedByServerBecomesServiceUnavailable() {
        // Класс SQLSTATE 08: СУБД оборвала соединение. Тип исключения другой — смотрим на код
        val failure = DataIntegrityViolationException("текст исключения", SQLException("This connection has been closed", "08003"))

        assertTrue(translator.translate(failure) is ServiceUnavailableException)
    }

    @Test
    fun ruleViolationsKeepTheirOwnCodes() {
        val rule = translator.translate(DataIntegrityViolationException("ограничение", SQLException("ERROR: недопустимый переход", "P0001")))

        assertTrue(rule is BusinessRuleException)
        assertEquals("недопустимый переход", rule.message)

        val duplicate = DataIntegrityViolationException("дубль", SQLException("duplicate key", "23505"))
        assertFalse(translator.isConnectionFailure(duplicate))
    }
}
