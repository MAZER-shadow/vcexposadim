package ru.se.ifmo.presumption.integration

import com.jayway.jsonpath.DocumentContext
import com.jayway.jsonpath.JsonPath
import org.hamcrest.Matchers
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.dao.DataAccessException
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.mock.web.MockHttpSession
import org.springframework.security.core.Authentication
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.web.context.HttpRequestResponseHolder
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import ru.se.ifmo.presumption.domain.enums.RoleCode
import ru.se.ifmo.presumption.dto.AuditFilter
import ru.se.ifmo.presumption.dto.ChangeRolesRequest
import ru.se.ifmo.presumption.dto.CreatePersonRequest
import ru.se.ifmo.presumption.dto.LoginRequest
import ru.se.ifmo.presumption.dto.PageRequest
import ru.se.ifmo.presumption.dto.UpdateCaseRequest
import ru.se.ifmo.presumption.exception.ForbiddenException
import ru.se.ifmo.presumption.exception.UnauthenticatedException
import ru.se.ifmo.presumption.security.EmployeeSessionContextRepository
import ru.se.ifmo.presumption.service.AccountService
import ru.se.ifmo.presumption.service.AuditService
import ru.se.ifmo.presumption.service.AuthService
import ru.se.ifmo.presumption.service.PersonService
import ru.se.ifmo.presumption.support.TestFixtures

/** Журнал аудита (FR-22, NFR-12): кто что видит и почему записи нельзя изменить. */
class AuditIT : ScenarioTest() {

    @Autowired
    lateinit var audit: AuditService

    @Test
    fun adminSeesWholeJournalAndOthersSeeOnlyTheirOwnActions() {
        val investigator = fixtures.employeeId(TestFixtures.INVESTIGATOR)
        val admin = fixtures.employeeId(TestFixtures.ADMIN)
        val caseId = asEmployee(TestFixtures.INVESTIGATOR) { cases.create(newCaseRequest()).id }

        val whole = asEmployee(TestFixtures.ADMIN) { audit.list(AuditFilter(size = 500)).content }
        assertTrue(whole.any { it.employeeId == investigator && it.entityName == "criminal_cases" && it.entityId == caseId }, "администратор видит чужие действия")

        val own = asEmployee(TestFixtures.INVESTIGATOR) { audit.list(AuditFilter(size = 500)).content }
        assertTrue(own.isNotEmpty())
        assertTrue(own.all { it.employeeId == investigator }, "следователь видит только свои действия")

        assertThrows(ForbiddenException::class.java) { asEmployee(TestFixtures.INVESTIGATOR) { audit.list(AuditFilter(employeeId = admin)) } }

        val history = asEmployee(TestFixtures.ADMIN) { audit.objectHistory("criminal_cases", caseId, PageRequest(0, 10)).content }
        assertEquals(listOf("INSERT"), history.map { it.actionCode })
        assertEquals(caseId, history.first().entityId)
        assertTrue(history.first().newData?.contains("\"case_number\"") == true, "запись о создании хранит созданную строку")
    }

    @Test
    fun objectHistoryOfAnEmployeeHoldsOnlyTheirOwnEntriesAndCountsThem() {
        // дело регистрирует следователь, а меняет его реквизиты администратор — у объекта записи двух сотрудников
        val caseId = asEmployee(TestFixtures.INVESTIGATOR) { cases.create(newCaseRequest()).id }
        asEmployee(TestFixtures.ADMIN) { cases.update(caseId, UpdateCaseRequest("158.2", "THEFT", null, null, "Описание изменено")) }

        val whole = asEmployee(TestFixtures.ADMIN) { audit.objectHistory("criminal_cases", caseId, PageRequest(0, 100)) }
        assertEquals(listOf("UPDATE", "INSERT"), whole.content.map { it.actionCode })

        val own = asEmployee(TestFixtures.INVESTIGATOR) { audit.objectHistory("criminal_cases", caseId, PageRequest(0, 100)) }
        assertEquals(listOf("INSERT"), own.content.map { it.actionCode }, "следователь видит в истории объекта только свои действия")
        assertEquals(1L, own.totalElements, "счётчик считает показанные записи, а не чужие")

        // страница в одну запись не остаётся пустой из-за чужой записи, которая пришлась бы на неё
        val first = asEmployee(TestFixtures.INVESTIGATOR) { audit.objectHistory("criminal_cases", caseId, PageRequest(0, 1)) }
        assertEquals(listOf("INSERT"), first.content.map { it.actionCode })
        assertEquals(1, first.totalPages)
    }

    @Test
    fun auditEntriesCannotBeChangedOrDeletedEvenBySql() {
        // журнал пополняют триггеры: регистрируем дело, чтобы в нём была запись независимо от порядка тестов
        asEmployee(TestFixtures.INVESTIGATOR) { cases.create(newCaseRequest()) }
        val auditId = jdbc.queryForObject("select min(audit_id) from audit_log", Long::class.java)!!
        val before = jdbc.queryForObject("select count(*) from audit_log", Long::class.java)

        val update = assertThrows(DataAccessException::class.java) { jdbc.update("update audit_log set action_code = 'DELETE' where audit_id = ?", auditId) }
        assertTrue(generateSequence<Throwable>(update) { it.cause }.any { it.message?.contains("Журнал аудита предназначен только для добавления") == true })
        assertThrows(DataAccessException::class.java) { jdbc.update("delete from audit_log where audit_id = ?", auditId) }
        assertEquals(before, jdbc.queryForObject("select count(*) from audit_log", Long::class.java))
    }
}

/** Вход и сессия (FR-01, FR-02). */
class AuthIT : ScenarioTest() {

    @Autowired
    lateinit var auth: AuthService

    @Autowired
    lateinit var accounts: AccountService

    @Autowired
    lateinit var sessions: EmployeeSessionContextRepository

    /** Контекст, который сервер соберёт для следующего запроса с той же сессией. */
    private fun authenticationForNextRequest(session: MockHttpSession): Authentication? =
        sessions.loadContext(HttpRequestResponseHolder(MockHttpServletRequest().apply { this.session = session }, MockHttpServletResponse())).authentication

    @Test
    fun loginOpensSessionAndWrongPasswordIsRejected() {
        val request = MockHttpServletRequest()
        val me = auth.login(LoginRequest(TestFixtures.INVESTIGATOR, fixtures.password), request, MockHttpServletResponse())
        assertEquals(TestFixtures.INVESTIGATOR, me.login)
        assertNotNull(request.session.getAttribute(EmployeeSessionContextRepository.EMPLOYEE_ID_ATTRIBUTE), "сессия открыта")
        SecurityContextHolder.clearContext()

        val loaded = authenticationForNextRequest(request.session as MockHttpSession)
        assertTrue(loaded!!.authorities.any { it.authority == "ROLE_INVESTIGATOR" }, "в сессии — права роли сотрудника")

        assertThrows(UnauthenticatedException::class.java) {
            auth.login(LoginRequest(TestFixtures.INVESTIGATOR, "не тот пароль"), MockHttpServletRequest(), MockHttpServletResponse())
        }
        assertThrows(UnauthenticatedException::class.java) {
            auth.login(LoginRequest("нет-такого-логина", fixtures.password), MockHttpServletRequest(), MockHttpServletResponse())
        }
    }

    @Test
    fun blockedAccountCannotLoginUntilUnblocked() {
        val login = fixtures.newEmployee(setOf(RoleCode.INVESTIGATOR))
        val id = fixtures.employeeId(login)
        asEmployee(TestFixtures.ADMIN) { accounts.setBlocked(id, true) }

        assertThrows(UnauthenticatedException::class.java) {
            auth.login(LoginRequest(login, fixtures.password), MockHttpServletRequest(), MockHttpServletResponse())
        }

        asEmployee(TestFixtures.ADMIN) { accounts.setBlocked(id, false) }
        val me = auth.login(LoginRequest(login, fixtures.password), MockHttpServletRequest(), MockHttpServletResponse())
        assertEquals(login, me.login, "после разблокировки вход восстанавливается")
        SecurityContextHolder.clearContext()
    }

    @Test
    fun roleChangeAppliesOnTheNextRequest() {
        val login = fixtures.newEmployee(setOf(RoleCode.INVESTIGATOR))
        val id = fixtures.employeeId(login)
        val request = MockHttpServletRequest()
        auth.login(LoginRequest(login, fixtures.password), request, MockHttpServletResponse())
        SecurityContextHolder.clearContext()

        asEmployee(TestFixtures.ADMIN) { accounts.changeRoles(id, ChangeRolesRequest(listOf("JUDGE"))) }

        val reloaded = authenticationForNextRequest(request.session as MockHttpSession)
        assertEquals(listOf("ROLE_JUDGE"), reloaded!!.authorities.map { it.authority }, "роли перечитываются из базы при каждом запросе")
    }
}

/** HTTP-слой: вход через REST, CSRF, коды ошибок и описание API для Swagger. */
class HttpIT : ScenarioTest() {

    @Autowired
    lateinit var mvc: MockMvc

    @Autowired
    lateinit var persons: PersonService

    @Test
    fun anonymousGetsJson401AndSwaggerIsOpen() {
        mvc.perform(get("/api/cases"))
            .andExpect(status().isUnauthorized)
            .andExpect(jsonPath("$.errorCode").value("UNAUTHENTICATED"))
        mvc.perform(get("/v3/api-docs"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.paths['/api/cases']").exists())
        mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk)
        mvc.perform(get("/login.html")).andExpect(status().isOk)
    }

    @Test
    fun everyOperationInApiDocsHasSummary() {
        val content = mvc.perform(get("/v3/api-docs")).andReturn().response.contentAsString
        val document: DocumentContext = JsonPath.parse(content)
        val paths: Map<String, Map<String, Map<String, Any>>> = document.read("$.paths")

        val operations = paths.flatMap { (path, methods) -> methods.map { (method, operation) -> "$method $path" to operation } }
        assertTrue(operations.size >= 65, "описано операций: ${operations.size}")

        val withoutSummary = operations.filter { (_, operation) -> operation["summary"] == null }.map { it.first }
        assertTrue(withoutSummary.isEmpty(), "у каждой операции должен быть summary: $withoutSummary")

        assertTrue(
            paths.keys.containsAll(
                listOf("/api/evidences/{id}/transfers", "/api/notifications/stream", "/api/archive", "/api/hearings/{id}/attendance/{participantId}"),
            ),
            "ключевые адреса из README и «Приложения Б» на месте",
        )

        // Описания полей тоже попадают в документацию
        val schema: Map<String, Any> = document.read("$.components.schemas.TransferEvidenceRequest")
        val properties = schema["properties"] as Map<String, Map<String, Any>>
        assertEquals("Кому передаётся", properties["toEmployeeId"]?.get("description"))
        assertEquals("Новое место хранения", properties["toLocation"]?.get("description"))
    }

    @Test
    fun loginRequiresCsrfAndThenProtectsChanges() {
        // Первый запрос получает cookie с CSRF-токеном
        val probe = mvc.perform(get("/actuator/health")).andReturn()
        val csrfCookie = probe.response.getCookie("XSRF-TOKEN") ?: error("сервер не выдал cookie XSRF-TOKEN")
        val token = csrfCookie.value
        val credentials = """{"login":"${TestFixtures.INVESTIGATOR}","password":"${fixtures.password}"}"""

        // Без токена изменение отклоняется
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(credentials))
            .andExpect(status().isForbidden)

        // С токеном вход открывает сессию
        val login = mvc.perform(
            post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).header("X-XSRF-TOKEN", token).cookie(csrfCookie).content(credentials),
        ).andExpect(status().isOk)
            .andExpect(jsonPath("$.login").value(TestFixtures.INVESTIGATOR))
            .andExpect(jsonPath("$.roles[0]").value("INVESTIGATOR"))
            .andReturn()
        val httpSession = login.request.getSession(false) as MockHttpSession

        mvc.perform(get("/api/auth/me").session(httpSession))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.login").value(TestFixtures.INVESTIGATOR))

        // Изменяющий запрос без CSRF-токена отклоняется даже в сессии
        val number = fixtures.caseNumber()
        val body = """{"caseNumber":"$number","articleCode":"158.1","categoryCode":"THEFT"}"""
        mvc.perform(post("/api/cases").session(httpSession).contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isForbidden)

        val created = mvc.perform(
            post("/api/cases").session(httpSession).contentType(MediaType.APPLICATION_JSON)
                .header("X-XSRF-TOKEN", token).cookie(csrfCookie).content(body),
        ).andExpect(status().isCreated)
            .andExpect(jsonPath("$.caseNumber").value(number))
            .andExpect(jsonPath("$.statusCode").value("registered"))
            .andReturn()
        val caseId: Int = JsonPath.read(created.response.contentAsString, "$.id")

        // Ошибка проверки данных — 400 с перечнем полей
        mvc.perform(
            post("/api/cases").session(httpSession).contentType(MediaType.APPLICATION_JSON)
                .header("X-XSRF-TOKEN", token).cookie(csrfCookie)
                .content("""{"caseNumber":"","articleCode":"158.1","categoryCode":"THEFT"}"""),
        ).andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"))
            .andExpect(jsonPath("$.fieldErrors.caseNumber").exists())

        // Нарушение правила — 422 с понятным сообщением
        mvc.perform(
            post("/api/cases/$caseId/status").session(httpSession).contentType(MediaType.APPLICATION_JSON)
                .header("X-XSRF-TOKEN", token).cookie(csrfCookie).content("""{"statusCode":"hearing"}"""),
        ).andExpect(status().isUnprocessableEntity)
            .andExpect(jsonPath("$.errorCode").value("BUSINESS_RULE_VIOLATION"))
            .andExpect(jsonPath("$.message").value(Matchers.containsString("registered -> hearing")))

        // Неверный пароль — 401 в JSON
        mvc.perform(
            post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .header("X-XSRF-TOKEN", token).cookie(csrfCookie)
                .content("""{"login":"${TestFixtures.INVESTIGATOR}","password":"wrong"}"""),
        ).andExpect(status().isUnauthorized)
            .andExpect(jsonPath("$.errorCode").value("UNAUTHENTICATED"))

        // Выход закрывает сессию
        mvc.perform(post("/api/auth/logout").session(httpSession).header("X-XSRF-TOKEN", token).cookie(csrfCookie))
            .andExpect(status().isOk)
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized)
    }

    @Test
    fun listEndpointsBindTheirQueryParameters() {
        val probe = mvc.perform(get("/actuator/health")).andReturn()
        val csrfCookie = probe.response.getCookie("XSRF-TOKEN") ?: error("сервер не выдал cookie XSRF-TOKEN")
        val login = mvc.perform(
            post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .header("X-XSRF-TOKEN", csrfCookie.value).cookie(csrfCookie)
                .content("""{"login":"${TestFixtures.ADMIN}","password":"${fixtures.password}"}"""),
        ).andExpect(status().isOk).andReturn()
        val session = login.request.getSession(false) as MockHttpSession
        val judgeId = fixtures.employeeId(TestFixtures.JUDGE)
        val clerkId = fixtures.employeeId(TestFixtures.CLERK)

        // Справочник сотрудников: страница без параметров, отбор по роли и выборка по идентификаторам
        mvc.perform(get("/api/employees").session(session))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.content[0].id").exists())
        mvc.perform(get("/api/employees?role=JUDGE").session(session))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.content[*].roles").value(Matchers.everyItem(Matchers.hasItem("JUDGE"))))
        mvc.perform(get("/api/employees?ids=$judgeId,$clerkId").session(session))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.totalElements").value(2))
            .andExpect(jsonPath("$.size").value(2))

        // Учётные записи администратору: поиск и выборка по идентификаторам
        mvc.perform(get("/api/admin/accounts?query=it-&size=3").session(session))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.size").value(3))
        mvc.perform(get("/api/admin/accounts?ids=$judgeId").session(session))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.content[0].id").value(judgeId))

        // Лица и дела: по идентификаторам, дела — ещё и по нескольким статусам через запятую
        val personId = asEmployee(TestFixtures.INVESTIGATOR) { persons.create(CreatePersonRequest("Запроснов", "Яков", null, null, null, null)).id }
        mvc.perform(get("/api/persons?ids=$personId,999999").session(session))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.totalElements").value(1))
        val caseId = asEmployee(TestFixtures.INVESTIGATOR) { cases.create(newCaseRequest()).id }
        mvc.perform(get("/api/cases?ids=$caseId&statusCode=registered,investigation").session(session))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.content[0].id").value(caseId))
        mvc.perform(get("/api/cases?ids=$caseId&statusCode=hearing,completed").session(session))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.totalElements").value(0))

        // Счётчики непрочитанных обоих видов
        mvc.perform(get("/api/notifications/unread-count").session(session)).andExpect(status().isOk).andExpect(jsonPath("$.count").isNumber)
        mvc.perform(get("/api/alerts/unread-count").session(session)).andExpect(status().isOk).andExpect(jsonPath("$.count").isNumber)
    }

    @Test
    fun clientMistakesGetClearJsonAnswers() {
        val probe = mvc.perform(get("/actuator/health")).andReturn()
        val csrfCookie = probe.response.getCookie("XSRF-TOKEN") ?: error("сервер не выдал cookie XSRF-TOKEN")
        val token = csrfCookie.value
        val login = mvc.perform(
            post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .header("X-XSRF-TOKEN", token).cookie(csrfCookie)
                .content("""{"login":"${TestFixtures.INVESTIGATOR}","password":"${fixtures.password}"}"""),
        ).andExpect(status().isOk).andReturn()
        val httpSession = login.request.getSession(false) as MockHttpSession

        // Метод, которого у адреса нет, — 405, а не внутренняя ошибка
        mvc.perform(post("/api/cases/1/archive").session(httpSession).header("X-XSRF-TOKEN", token).cookie(csrfCookie))
            .andExpect(status().isMethodNotAllowed)
            .andExpect(jsonPath("$.errorCode").value("METHOD_NOT_ALLOWED"))

        // Неизвестный адрес — 404 в JSON
        mvc.perform(get("/api/nothing").session(httpSession)).andExpect(status().isNotFound).andExpect(jsonPath("$.errorCode").value("NOT_FOUND"))

        // Идентификатор не читается как число — 400 в JSON
        mvc.perform(get("/api/cases/abc").session(httpSession))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"))
    }
}
