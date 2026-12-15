package ru.se.ifmo.presumption.unit

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.mock.web.MockHttpSession
import org.springframework.security.web.context.HttpRequestResponseHolder
import ru.se.ifmo.presumption.domain.entity.Employee
import ru.se.ifmo.presumption.repository.EmployeeRepository
import ru.se.ifmo.presumption.repository.EmployeeRoleRepository
import ru.se.ifmo.presumption.security.EmployeePrincipal
import ru.se.ifmo.presumption.security.EmployeeSessionContextRepository

/** Чтение сотрудника для контекста безопасности: один раз за запрос, каждый новый запрос — из базы — без базы. */
class EmployeeSessionContextRepositoryTest {

    private val employees = mock<EmployeeRepository>()
    private val roles = mock<EmployeeRoleRepository>()
    private val repository = EmployeeSessionContextRepository(employees, roles)

    private fun requestOf(employeeId: Long? = JUDGE_ID): MockHttpServletRequest = MockHttpServletRequest().apply {
        session = MockHttpSession()
        employeeId?.let { session.setAttribute(EmployeeSessionContextRepository.EMPLOYEE_ID_ATTRIBUTE, it) }
    }

    @Test
    fun employeeIsReadFromDatabaseOncePerRequest() {
        `when`(employees.findByEmployeeIdAndIsActiveTrue(JUDGE_ID)).thenReturn(Employee().apply { login = "it-judge" })
        `when`(roles.findRoleCodes(JUDGE_ID)).thenReturn(listOf("JUDGE"))
        val request = requestOf()

        val first = repository.loadContext(HttpRequestResponseHolder(request, MockHttpServletResponse()))
        // контейнер прогоняет тот же запрос через фильтры ещё раз — например, закрывает открытый поток уведомлений
        val second = repository.loadContext(HttpRequestResponseHolder(request, MockHttpServletResponse()))

        assertSame(first, second)
        val principal = requireNotNull(first.authentication).principal as EmployeePrincipal
        assertEquals(JUDGE_ID, principal.id)
        assertEquals(setOf("JUDGE"), principal.roles)
        verify(employees).findByEmployeeIdAndIsActiveTrue(JUDGE_ID)
        verify(roles).findRoleCodes(JUDGE_ID)
    }

    @Test
    fun eachNewRequestReadsRolesAgain() {
        `when`(employees.findByEmployeeIdAndIsActiveTrue(JUDGE_ID)).thenReturn(Employee().apply { login = "it-judge" })
        `when`(roles.findRoleCodes(JUDGE_ID)).thenReturn(listOf("JUDGE"))

        val before = repository.loadContext(HttpRequestResponseHolder(requestOf(), MockHttpServletResponse()))
        // роль сменили между запросами — новый запрос обязан это увидеть
        `when`(roles.findRoleCodes(JUDGE_ID)).thenReturn(listOf("PROSECUTOR"))
        val after = repository.loadContext(HttpRequestResponseHolder(requestOf(), MockHttpServletResponse()))

        assertEquals(setOf("JUDGE"), (requireNotNull(before.authentication).principal as EmployeePrincipal).roles)
        assertEquals(setOf("PROSECUTOR"), (requireNotNull(after.authentication).principal as EmployeePrincipal).roles)
    }

    @Test
    fun requestWithoutLoginDoesNotTouchDatabase() {
        val context = repository.loadContext(HttpRequestResponseHolder(requestOf(employeeId = null), MockHttpServletResponse()))

        assertNull(context.authentication)
        verifyNoInteractions(employees, roles)
    }

    @Test
    fun blockedEmployeeIsNotFound() {
        `when`(employees.findByEmployeeIdAndIsActiveTrue(JUDGE_ID)).thenReturn(null)

        val context = repository.loadContext(HttpRequestResponseHolder(requestOf(), MockHttpServletResponse()))

        assertNull(context.authentication)
    }

    private companion object {
        const val JUDGE_ID = 7L
    }
}
