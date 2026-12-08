package ru.se.ifmo.presumption.integration

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.dao.DataAccessException
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException
import org.springframework.security.core.context.SecurityContextHolder
import ru.se.ifmo.presumption.domain.enums.CaseStatusCode
import ru.se.ifmo.presumption.dto.CaseFilter
import ru.se.ifmo.presumption.dto.ChangeCaseStatusRequest
import ru.se.ifmo.presumption.dto.CreatePersonRequest
import ru.se.ifmo.presumption.dto.LinkPersonRequest
import ru.se.ifmo.presumption.exception.BusinessRuleException
import ru.se.ifmo.presumption.exception.ConflictException
import ru.se.ifmo.presumption.exception.ForbiddenException
import ru.se.ifmo.presumption.exception.ValidationException
import ru.se.ifmo.presumption.service.PersonService
import ru.se.ifmo.presumption.support.TestFixtures
import ru.se.ifmo.presumption.support.WithEmployee

/** Реестр дел и лица: регистрация, стадии, история статусов и доступ (UC-2, FR-03, FR-04, FR-05). */
class CaseIT : ScenarioTest() {

    @Autowired
    lateinit var persons: PersonService

    @WithEmployee(TestFixtures.INVESTIGATOR)
    @Test
    fun investigatorRegistersCaseAndMovesItThroughStages() {
        val created = cases.create(newCaseRequest())
        assertEquals("registered", created.statusCode)
        assertEquals(fixtures.employeeId(TestFixtures.INVESTIGATOR), created.investigatorId)

        val investigating = cases.changeStatus(created.id, ChangeCaseStatusRequest(CaseStatusCode.INVESTIGATION.code))
        val inCourt = cases.changeStatus(created.id, ChangeCaseStatusRequest(CaseStatusCode.TRANSFERRED_TO_COURT.code))
        assertEquals("investigation", investigating.statusCode)
        assertEquals("transferred_to_court", inCourt.statusCode)

        // История пишется триггером этапа 2; актёр передан через настройку соединения
        val history = cases.statusHistory(created.id)
        assertEquals(listOf("registered", "investigation"), history.mapNotNull { it.oldStatusCode })
        assertEquals(listOf("investigation", "transferred_to_court"), history.map { it.newStatusCode })
        assertTrue(history.all { it.changedByEmployeeId == created.investigatorId }, "кто менял статус — известно")
    }

    @WithEmployee(TestFixtures.INVESTIGATOR)
    @Test
    fun auditLogKnowsWhoChangedTheCase() {
        val created = cases.create(newCaseRequest())
        cases.changeStatus(created.id, ChangeCaseStatusRequest(CaseStatusCode.INVESTIGATION.code))

        val actor = jdbc.queryForObject(
            "select employee_id from audit_log where entity_name = 'criminal_cases' and entity_id = ? and action_code = 'UPDATE' order by audit_id desc limit 1",
            Long::class.java,
            created.id,
        )
        assertEquals(created.investigatorId, actor, "в audit_log записан сотрудник, выполнивший операцию (FR-22)")
    }

    @WithEmployee(TestFixtures.INVESTIGATOR)
    @Test
    fun duplicateCaseNumberIsRejectedWithoutSaving() {
        val number = fixtures.caseNumber()
        cases.create(newCaseRequest(number = number))
        assertThrows(ConflictException::class.java) { cases.create(newCaseRequest(number = number)) }
        assertEquals(1L, jdbc.queryForObject("select count(*) from criminal_cases where case_number = ?", Long::class.java, number))
    }

    @WithEmployee(TestFixtures.INVESTIGATOR)
    @Test
    fun caseCannotSkipStagesByPolicy() {
        val created = cases.create(newCaseRequest())
        val error = assertThrows(BusinessRuleException::class.java) {
            cases.changeStatus(created.id, ChangeCaseStatusRequest(CaseStatusCode.HEARING.code))
        }
        assertTrue(error.message.contains("registered -> hearing"))
        assertEquals("registered", cases.getCard(created.id).case.statusCode)
    }

    @WithEmployee(TestFixtures.ADMIN)
    @Test
    fun caseCannotSkipStagesByTriggerOfStageTwo() {
        val created = cases.create(newCaseRequest(investigatorId = fixtures.employeeId(TestFixtures.INVESTIGATOR)))
        // Обход приложения: прямой UPDATE мимо всех стадий должен отклонить триггер fn_check_case_status
        val error = assertThrows(DataAccessException::class.java) {
            jdbc.update("update criminal_cases set status_id = ? where case_id = ?", fixtures.statusId("archived"), created.id)
        }
        assertTrue(generateSequence<Throwable>(error) { it.cause }.any { it.message?.contains("Недопустимый переход статуса дела") == true })
        assertEquals("registered", cases.getCard(created.id).case.statusCode)
    }

    @WithEmployee(TestFixtures.INVESTIGATOR)
    @Test
    fun investigatorSeesOnlyOwnCases() {
        val created = cases.create(newCaseRequest())
        val visible = cases.list(CaseFilter(size = 100)).content
        assertTrue(visible.any { it.id == created.id })
        assertTrue(visible.all { it.investigatorId == fixtures.employeeId(TestFixtures.INVESTIGATOR) }, "чужие дела не попадают в реестр следователя")
    }

    @WithEmployee(TestFixtures.INVESTIGATOR)
    @Test
    fun registryFiltersByCategoryCode() {
        val created = cases.create(newCaseRequest(categoryCode = "FRAUD"))
        val fraud = cases.list(CaseFilter(categoryCode = "FRAUD", query = created.caseNumber, size = 100)).content
        val theft = cases.list(CaseFilter(categoryCode = "THEFT", query = created.caseNumber, size = 100)).content
        assertEquals(listOf(created.id), fraud.map { it.id }, "фильтр по коду категории находит дело своей категории")
        assertTrue(theft.isEmpty(), "дело другой категории в выборку не попадает")

        val error = assertThrows(ValidationException::class.java) { cases.list(CaseFilter(categoryCode = "UNKNOWN", size = 10)) }
        assertTrue(error.message.contains("Неизвестная категория дела"), error.message)
    }

    @Test
    fun investigatorOfAnotherCaseCannotReadOrChangeIt() {
        // Дело регистрирует первый следователь, а работать с ним пробует второй
        val created = asEmployee(TestFixtures.INVESTIGATOR) { cases.create(newCaseRequest()).id }
        asEmployee(TestFixtures.INVESTIGATOR_2) {
            assertThrows(ForbiddenException::class.java) { cases.getCard(created) }
            assertThrows(ForbiddenException::class.java) { cases.changeStatus(created, ChangeCaseStatusRequest(CaseStatusCode.INVESTIGATION.code)) }
        }
    }

    @Test
    fun personCaseStatusHidesCasesTheEmployeeMayNotRead() {
        // Лицо связано с делом первого следователя; второй не должен узнать об этом деле даже из списка дел лица
        val (caseId, personId) = asEmployee(TestFixtures.INVESTIGATOR) {
            val newCase = cases.create(newCaseRequest())
            val person = persons.create(CreatePersonRequest("Свидетелев", "Пётр", null, null, null, null))
            persons.linkToCase(newCase.id, LinkPersonRequest(person.id, "witness"))
            newCase.id to person.id
        }
        asEmployee(TestFixtures.INVESTIGATOR_2) {
            assertTrue(persons.personCaseStatus(personId).isEmpty(), "чужие дела в статусе лица не показываются")
        }
        asEmployee(TestFixtures.INVESTIGATOR) {
            assertEquals(listOf(caseId), persons.personCaseStatus(personId).map { it.caseId })
        }
    }

    @Test
    fun anonymousCannotRegisterCase() {
        // Запрос без входа: контекст безопасности пуст
        val previous = SecurityContextHolder.getContext()
        SecurityContextHolder.clearContext()
        try {
            assertThrows(AuthenticationCredentialsNotFoundException::class.java) { cases.create(newCaseRequest()) }
        } finally {
            SecurityContextHolder.setContext(previous)
        }
    }

    @WithEmployee(TestFixtures.PROSECUTOR)
    @Test
    fun prosecutorCannotRegisterCase() {
        assertThrows(AccessDeniedException::class.java) { cases.create(newCaseRequest()) }
    }
}
