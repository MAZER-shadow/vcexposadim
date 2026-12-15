package ru.se.ifmo.presumption.unit

import jakarta.servlet.FilterChain
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.dao.DataAccessResourceFailureException
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.http.MediaType
import org.springframework.jdbc.CannotGetJdbcConnectionException
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.transaction.CannotCreateTransactionException
import ru.se.ifmo.presumption.dbfn.DbErrorTranslator
import ru.se.ifmo.presumption.security.DatabaseFailureFilter

/** Фильтр ответа 503 при отказе базы: JSON вместо страницы ошибки, чужие ошибки проходят дальше — без базы. */
class DatabaseFailureFilterTest {

    private val filter = DatabaseFailureFilter(DbErrorTranslator())

    private val noConnection =
        DataAccessResourceFailureException("Unable to acquire JDBC Connection [HikariPool-1 - Connection is not available, request timed out after 5001ms]")

    @Test
    fun connectionFailureIsAnsweredWithJson503() {
        val response = MockHttpServletResponse()

        filter.doFilter(MockHttpServletRequest("GET", "/api/cases"), response, FilterChain { _, _ -> throw noConnection })

        assertEquals(503, response.status)
        assertTrue((response.contentType ?: "").startsWith(MediaType.APPLICATION_JSON_VALUE), response.contentType)
        val body = response.contentAsString
        assertTrue(body.contains("\"errorCode\":\"SERVICE_UNAVAILABLE\""), body)
        assertTrue(body.contains("нет связи с базой данных"), body)
        assertFalse(body.contains("HikariPool"), "технические подробности клиенту не уходят: $body")
    }

    @Test
    fun transactionThatCannotStartIsAnsweredWithJson503() {
        val response = MockHttpServletResponse()
        val failure = CannotCreateTransactionException("Could not open JPA EntityManager for transaction", CannotGetJdbcConnectionException("Connection refused"))

        filter.doFilter(MockHttpServletRequest("POST", "/api/cases"), response, FilterChain { _, _ -> throw failure })

        assertEquals(503, response.status)
        assertTrue(response.contentAsString.contains("\"errorCode\":\"SERVICE_UNAVAILABLE\""))
    }

    @Test
    fun otherErrorsAreNotDisguisedAsOutage() {
        val response = MockHttpServletResponse()

        assertThrows(IllegalStateException::class.java) {
            filter.doFilter(MockHttpServletRequest("GET", "/api/cases"), response, FilterChain { _, _ -> throw IllegalStateException("ошибка программы") })
        }
        assertThrows(DataIntegrityViolationException::class.java) {
            filter.doFilter(
                MockHttpServletRequest("GET", "/api/cases"),
                response,
                FilterChain { _, _ -> throw DataIntegrityViolationException("нарушение ограничения") },
            )
        }
        assertEquals(200, response.status)
    }

    @Test
    fun startedResponseIsNotRewritten() {
        val response = MockHttpServletResponse()

        assertThrows(DataAccessResourceFailureException::class.java) {
            filter.doFilter(
                MockHttpServletRequest("GET", "/api/cases"),
                response,
                FilterChain { _, servletResponse ->
                    servletResponse.writer.write("begin")
                    servletResponse.flushBuffer()
                    throw noConnection
                },
            )
        }
        assertEquals("begin", response.contentAsString)
    }
}
