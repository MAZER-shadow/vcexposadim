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
import ru.se.ifmo.presumption.dto.CaseCountsView
import ru.se.ifmo.presumption.dto.CaseFilter
import ru.se.ifmo.presumption.dto.ChangeCaseStatusRequest
import ru.se.ifmo.presumption.dto.CreateDeadlineRequest
import ru.se.ifmo.presumption.dto.CreateEvidenceRequest
import ru.se.ifmo.presumption.dto.CreatePersonRequest
import ru.se.ifmo.presumption.dto.LinkPersonRequest
import ru.se.ifmo.presumption.dto.PageRequest
import ru.se.ifmo.presumption.dto.PageResponse
import ru.se.ifmo.presumption.dto.PlanHearingRequest
import ru.se.ifmo.presumption.exception.BusinessRuleException
import ru.se.ifmo.presumption.exception.ConflictException
import ru.se.ifmo.presumption.exception.ForbiddenException
import ru.se.ifmo.presumption.exception.ValidationException
import ru.se.ifmo.presumption.service.DeadlineService
import ru.se.ifmo.presumption.service.EvidenceService
import ru.se.ifmo.presumption.service.HearingService
import ru.se.ifmo.presumption.service.PersonService
import ru.se.ifmo.presumption.support.TestFixtures
import ru.se.ifmo.presumption.support.WithEmployee
import java.time.Duration
import java.time.Instant

/** Реестр дел и лица: регистрация, стадии, история статусов и доступ (UC-2, FR-03, FR-04, FR-05). */
class CaseIT : ScenarioTest() {

    @Autowired
    lateinit var persons: PersonService

    @Autowired
    lateinit var deadlines: DeadlineService

    @Autowired
    lateinit var evidences: EvidenceService

    @Autowired
    lateinit var hearings: HearingService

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
            assertTrue(persons.personCaseStatus(personId, PageRequest()).content.isEmpty(), "чужие дела в статусе лица не показываются")
        }
        asEmployee(TestFixtures.INVESTIGATOR) {
            assertEquals(listOf(caseId), persons.personCaseStatus(personId, PageRequest()).content.map { it.caseId })
        }
    }

    @Test
    fun personCasesArePagedAndCountOnlyCasesTheEmployeeMayRead() {
        val investigator = fixtures.employeeId(TestFixtures.INVESTIGATOR)
        val other = fixtures.employeeId(TestFixtures.INVESTIGATOR_2)
        // лицо участвует в пяти делах: три ведёт один следователь, два — другой
        val (own, foreign, personId) = asEmployee(TestFixtures.ADMIN) {
            val person = persons.create(CreatePersonRequest("Пагинационов", "Лев", null, null, null, null))
            fun register(investigatorId: Long, role: String): Long {
                val case = cases.create(newCaseRequest(investigatorId = investigatorId))
                persons.linkToCase(case.id, LinkPersonRequest(person.id, role))
                return case.id
            }
            val own = (1..3).map { register(investigator, "witness") }
            val foreign = (1..2).map { register(other, "suspect") }
            // в последнем чужом деле у лица вторая роль — дело занимает две строки
            persons.linkToCase(foreign.last(), LinkPersonRequest(person.id, "witness"))
            Triple(own, foreign, person.id)
        }

        // Следователь: страница заполнена целиком, «всего» и число страниц считают только его дела
        val mine = asEmployee(TestFixtures.INVESTIGATOR) { persons.personCaseStatus(personId, PageRequest(0, 2)) }
        assertEquals(3L, mine.totalElements, "«всего» не учитывает чужие дела")
        assertEquals(2, mine.totalPages)
        assertEquals(2, mine.content.size, "страница не пустует из-за отсеянных чужих дел")
        assertTrue(own.containsAll(mine.content.map { it.caseId }))
        val second = asEmployee(TestFixtures.INVESTIGATOR) { persons.personCaseStatus(personId, PageRequest(1, 2)) }
        assertEquals(1, second.content.size)
        assertEquals(own.toSet(), (mine.content + second.content).map { it.caseId }.toSet())

        // У лица с двумя ролями в одном деле две строки — по одной на роль
        val all = asEmployee(TestFixtures.ADMIN) { persons.personCaseStatus(personId, PageRequest()) }
        assertEquals(6L, all.totalElements)
        assertEquals(2, all.content.count { it.caseId == foreign.last() })
        assertEquals(3L, asEmployee(TestFixtures.INVESTIGATOR_2) { persons.personCaseStatus(personId, PageRequest()).totalElements })
    }

    @WithEmployee(TestFixtures.INVESTIGATOR)
    @Test
    fun cardCountsRecordsAndTabsArePaged() {
        val case = caseTransferredToCourt()
        val lastNames = listOf("Яковлев", "Андреев", "Сергеев", "Борисов", "Дмитриев")
        val personIds = lastNames.map { lastName ->
            val person = persons.create(CreatePersonRequest(lastName, "Иван", null, null, null, null))
            persons.linkToCase(case.id, LinkPersonRequest(person.id, "witness"))
            person.id
        }
        val evidenceIds = (1..5).map { index -> evidences.create(CreateEvidenceRequest(case.id, "document", "Доказательство $index", null, "Сейф 1")).id }
        (1..5).forEach { index ->
            deadlines.create(case.id, CreateDeadlineRequest("investigation", Instant.now().plus(Duration.ofDays(index.toLong())), "Шаг $index"))
        }
        val room = jdbc.queryForObject("select courtroom_id from courtrooms where name = ?", Long::class.java, "Зал № 101")!!
        val firstSlot = Instant.now().plus(Duration.ofDays(400)) // далеко в будущем: не пересекается со слотами тестов заседаний
        repeat(3) { index ->
            val slot = firstSlot.plus(Duration.ofDays(index.toLong()))
            asEmployee(TestFixtures.CLERK) {
                hearings.plan(PlanHearingRequest(case.id, fixtures.employeeId(TestFixtures.JUDGE), room, slot, slot.plusSeconds(3600)))
            }
        }

        // Карточка отдаёт числа записей для ярлыков вкладок — без самих списков
        assertEquals(CaseCountsView(persons = 5, deadlines = 5, evidence = 5, hearings = 3), cases.getCard(case.id).counts)

        // Каждая вкладка грузится своей страницей; страницы вместе дают все записи без повторов
        fun <T : Any> allPages(total: Int, load: (Int) -> PageResponse<T>): List<T> {
            val pages = (0 until (total + 1) / 2).map { load(it) }
            assertEquals(total.toLong(), pages.first().totalElements, "«всего» совпадает с ярлыком вкладки")
            assertEquals(pages.first().totalPages, pages.size)
            assertEquals(total, pages.sumOf { it.content.size }, "страницы вместе дают все записи")
            return pages.flatMap { it.content }
        }
        val participantPages = allPages(5) { persons.listCasePersons(case.id, PageRequest(it, 2)) }
        assertEquals(lastNames.sorted(), participantPages.map { it.lastName }, "участники — по алфавиту, строка не повторяется")
        assertEquals(personIds.toSet(), participantPages.map { it.personId }.toSet())
        val deadlineRows = allPages(5) { deadlines.listByCase(case.id, PageRequest(it, 2)) }
        assertEquals((1..5).map { "Шаг $it" }, deadlineRows.map { it.description }, "сроки — по возрастанию даты")
        val evidenceRows = allPages(5) { evidences.listByCase(case.id, PageRequest(it, 2)) }
        assertEquals(evidenceIds.reversed(), evidenceRows.map { it.id }, "доказательства — свежие сверху")
        val hearingRows = allPages(3) { hearings.listByCase(case.id, PageRequest(it, 2)) }
        assertEquals(hearingRows.map { it.startsAt }.sorted(), hearingRows.map { it.startsAt }, "заседания — в хронологическом порядке")

        // Посторонний следователь не читает и вкладки дела
        asEmployee(TestFixtures.INVESTIGATOR_2) {
            assertThrows(ForbiddenException::class.java) { persons.listCasePersons(case.id, PageRequest()) }
            assertThrows(ForbiddenException::class.java) { deadlines.listByCase(case.id, PageRequest()) }
            assertThrows(ForbiddenException::class.java) { evidences.listByCase(case.id, PageRequest()) }
            assertThrows(ForbiddenException::class.java) { hearings.listByCase(case.id, PageRequest()) }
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
