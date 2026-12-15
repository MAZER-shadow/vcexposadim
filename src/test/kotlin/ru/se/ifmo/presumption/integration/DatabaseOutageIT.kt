package ru.se.ifmo.presumption.integration

import com.jayway.jsonpath.JsonPath
import com.zaxxer.hikari.HikariDataSource
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.doThrow
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.dao.DataAccessResourceFailureException
import org.springframework.data.domain.PageRequest
import org.springframework.http.MediaType
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import ru.se.ifmo.presumption.domain.enums.RoleCode
import ru.se.ifmo.presumption.repository.CriminalCaseRepository
import ru.se.ifmo.presumption.repository.EmployeeRepository
import ru.se.ifmo.presumption.security.EmployeeSessionContextRepository
import ru.se.ifmo.presumption.service.AccountService
import ru.se.ifmo.presumption.support.TestFixtures
import javax.sql.DataSource

/**
 * Отказ базы данных во время работы: клиент получает понятный JSON 503 —
 * со страницы с сессией, с любого адреса, где база отказала уже в сервисе, и на странице входа,
 * где раньше такая авария выглядела как «Неверный логин или пароль».
 *
 * Отказ имитируется на хранилищах: именно их читают фильтры безопасности, проверка пароля
 * и реестр дел. Настоящее падение базы проверено на стенде — docs/Архитектура.md, «Отказ базы данных».
 */
class DatabaseOutageIT : ScenarioTest() {

    @Autowired
    lateinit var mvc: MockMvc

    @Autowired
    lateinit var dataSource: DataSource

    @Autowired
    lateinit var accounts: AccountService

    @MockitoSpyBean
    lateinit var employees: EmployeeRepository

    @MockitoSpyBean
    lateinit var criminalCases: CriminalCaseRepository

    /** Имитирует отказ базы для чтения сотрудников: так ведёт себя запрос, когда СУБД недоступна. */
    private fun employeesAreUnreachable() {
        doThrow(DataAccessResourceFailureException("Unable to acquire JDBC Connection"))
            .`when`(employees).findByEmployeeIdAndIsActiveTrue(anyLong())
        doThrow(DataAccessResourceFailureException("Unable to acquire JDBC Connection"))
            .`when`(employees).findByLogin(anyString())
    }

    @Test
    fun requestWithSessionGetsJson503InsteadOfServerErrorPage() {
        val employeeId = fixtures.employeeId(TestFixtures.INVESTIGATOR)
        employeesAreUnreachable()

        val result = mvc.perform(get("/api/cases").sessionAttr(EmployeeSessionContextRepository.EMPLOYEE_ID_ATTRIBUTE, employeeId)).andReturn()

        assertEquals(503, result.response.status)
        assertTrue((result.response.contentType ?: "").startsWith(MediaType.APPLICATION_JSON_VALUE), result.response.contentType)
        val errorCode: String = JsonPath.parse(result.response.contentAsString).read("$.errorCode")
        val message: String = JsonPath.parse(result.response.contentAsString).read("$.message")
        assertEquals("SERVICE_UNAVAILABLE", errorCode)
        assertEquals("Сервис временно недоступен: нет связи с базой данных. Повторите через минуту", message)
        assertFalse(result.response.contentAsString.contains("HikariPool"), "технические подробности клиенту не уходят")
    }

    @Test
    fun failureInsideServiceIsAnsweredWithJson503() {
        val employeeId = fixtures.employeeId(TestFixtures.ADMIN)
        // Сотрудник читается из базы свободно — отказ происходит позже, в реестре дел.
        // Аргументы заданы целиком, без шаблонов: так сервис ищет дела для администратора без фильтров
        doThrow(DataAccessResourceFailureException("Unable to acquire JDBC Connection"))
            .`when`(criminalCases).search(null, null, null, null, null, PageRequest.of(0, 7))

        val result = mvc.perform(
            get("/api/cases?page=0&size=7").sessionAttr(EmployeeSessionContextRepository.EMPLOYEE_ID_ATTRIBUTE, employeeId),
        ).andReturn()

        assertEquals(503, result.response.status)
        val errorCode: String = JsonPath.parse(result.response.contentAsString).read("$.errorCode")
        assertEquals("SERVICE_UNAVAILABLE", errorCode)
    }

    @Test
    fun loginReportsServiceUnavailableInsteadOfWrongPassword() {
        val credentials = """{"login":"${TestFixtures.INVESTIGATOR}","password":"${fixtures.password}"}"""
        val probe = mvc.perform(get("/actuator/health")).andReturn()
        val csrfCookie = probe.response.getCookie("XSRF-TOKEN") ?: error("сервер не выдал cookie XSRF-TOKEN")
        employeesAreUnreachable()

        val result = mvc.perform(
            post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).header("X-XSRF-TOKEN", csrfCookie.value).cookie(csrfCookie).content(credentials),
        ).andReturn()

        assertEquals(503, result.response.status)
        val errorCode: String = JsonPath.parse(result.response.contentAsString).read("$.errorCode")
        assertEquals("SERVICE_UNAVAILABLE", errorCode)
        assertFalse(result.response.contentAsString.contains("Неверный логин или пароль"), result.response.contentAsString)
        assertNull(result.request.getSession(false)?.getAttribute(EmployeeSessionContextRepository.EMPLOYEE_ID_ATTRIBUTE), "сессия не открывается")
    }

    @Test
    fun blockedAccountIsStillRejectedAsWrongCredentials() {
        // Spring Security упаковывает блокировку в то же исключение, что и отказ базы, — ответы должны различаться
        val login = fixtures.newEmployee(setOf(RoleCode.INVESTIGATOR))
        asEmployee(TestFixtures.ADMIN) { accounts.setBlocked(fixtures.employeeId(login), true) }
        val result = postLogin("""{"login":"$login","password":"${fixtures.password}"}""")

        assertEquals(401, result.response.status)
        val errorCode: String = JsonPath.parse(result.response.contentAsString).read("$.errorCode")
        assertEquals("UNAUTHENTICATED", errorCode)
    }

    @Test
    fun unexpectedFailureIsNotDisguisedAsWrongPassword() {
        doThrow(IllegalStateException("ошибка программы")).`when`(employees).findByLogin(anyString())
        val result = postLogin("""{"login":"${TestFixtures.INVESTIGATOR}","password":"${fixtures.password}"}""")

        assertEquals(500, result.response.status)
        val errorCode: String = JsonPath.parse(result.response.contentAsString).read("$.errorCode")
        assertEquals("INTERNAL_ERROR", errorCode)
        assertFalse(result.response.contentAsString.contains("Неверный логин или пароль"), result.response.contentAsString)
    }

    /** Отправляет запрос входа с CSRF-токеном, как это делает страница входа. */
    private fun postLogin(credentials: String): MvcResult {
        val probe = mvc.perform(get("/actuator/health")).andReturn()
        val csrfCookie = probe.response.getCookie("XSRF-TOKEN") ?: error("сервер не выдал cookie XSRF-TOKEN")
        return mvc.perform(
            post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).header("X-XSRF-TOKEN", csrfCookie.value).cookie(csrfCookie).content(credentials),
        ).andReturn()
    }

    @Test
    fun poolAndDriverStopWaitingInsteadOfHanging() {
        val pool = dataSource.unwrap(HikariDataSource::class.java)
        assertEquals(5000, pool.hikariConfigMXBean.connectionTimeout, "пул ждёт свободное соединение 5 секунд")

        pool.connection.use { connection ->
            assertEquals(30_000, connection.networkTimeout, "драйвер ждёт ответ базы 30 секунд")
        }
    }
}
