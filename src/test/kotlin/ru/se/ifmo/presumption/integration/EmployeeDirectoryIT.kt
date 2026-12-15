package ru.se.ifmo.presumption.integration

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import ru.se.ifmo.presumption.domain.enums.RoleCode
import ru.se.ifmo.presumption.dto.AssignProsecutorRequest
import ru.se.ifmo.presumption.dto.CaseFilter
import ru.se.ifmo.presumption.dto.CreatePersonRequest
import ru.se.ifmo.presumption.dto.PageRequest
import ru.se.ifmo.presumption.service.AccountService
import ru.se.ifmo.presumption.service.PersonService
import ru.se.ifmo.presumption.service.ProsecutorService
import ru.se.ifmo.presumption.support.TestFixtures

/**
 * Справочник сотрудников (FR-02): формы предлагают только активные учётные записи,
 * поиск и отбор по роли применяются до разбиения на страницы.
 */
class EmployeeDirectoryIT : ScenarioTest() {

    @Autowired
    lateinit var accounts: AccountService

    @Test
    fun directoryListsOnlyActiveEmployees() {
        val login = fixtures.newEmployee(setOf(RoleCode.JUDGE), "Заблокировов")
        val id = fixtures.employeeId(login)
        asEmployee(TestFixtures.ADMIN) { accounts.setBlocked(id, true) }

        assertTrue(accounts.listActive(PageRequest(0, 100), "Заблокировов").content.isEmpty(), "заблокированный сотрудник не попадает в справочник для форм")
        assertTrue(accounts.listActive(PageRequest(0, 100), null, "JUDGE").content.none { it.id == id })
        assertTrue(accounts.listActive(PageRequest(), null, null, listOf(id)).content.isEmpty())
        assertEquals(false, accounts.get(id).active, "а его карточка читается — с признаком блокировки")

        // администратор находит заблокированного среди учётных записей — чтобы разблокировать
        val blocked = asEmployee(TestFixtures.ADMIN) { accounts.list(PageRequest(), "Заблокировов").content }
        assertEquals(listOf(id), blocked.map { it.id })
        assertEquals(false, blocked.single().active)
    }

    @Test
    fun searchAndRoleFilterAreAppliedBeforePaging() {
        val lastName = "Поисков" + fixtures.caseNumber().takeLast(4)
        val created = (1..25).map { fixtures.newEmployee(setOf(RoleCode.JUDGE), lastName) }
        val createdIds = created.map { fixtures.employeeId(it) }.toSet()

        val first = accounts.listActive(PageRequest(0, 10), lastName)
        assertEquals(25L, first.totalElements, "«всего» считают только найденные сотрудники")
        assertEquals(3, first.totalPages)
        assertEquals(10, first.content.size, "страница заполнена, а не обрезана после разбиения")
        val found = (0 until first.totalPages).flatMap { accounts.listActive(PageRequest(it, 10), lastName).content }
        assertEquals(createdIds, found.map { it.id }.toSet(), "страницы вместе дают всех найденных, без повторов")
        assertEquals(
            createdIds,
            accounts.listActive(PageRequest(0, 100), lastName.lowercase(), "JUDGE").content.map { it.id }.toSet(),
            "отбор по роли не теряет найденных, поиск нечувствителен к регистру",
        )

        // по идентификаторам — только заданные сотрудники: так журнал узнаёт фамилии по записям страницы
        val wanted = createdIds.take(3)
        assertEquals(wanted.toSet(), accounts.listActive(PageRequest(), null, null, wanted).content.map { it.id }.toSet())
    }
}

/** Отбор записей по идентификаторам и нескольким статусам: так работают выбор в формах и названия в журнале действий. */
class ListLookupIT : ScenarioTest() {

    @Autowired
    lateinit var persons: PersonService

    @Autowired
    lateinit var prosecutors: ProsecutorService

    @Test
    fun registryReturnsOnlyRequestedCasesWithinAccess() {
        val mine = (1..3).map { asEmployee(TestFixtures.INVESTIGATOR) { cases.create(newCaseRequest()).id } }
        val foreign = (1..2).map { asEmployee(TestFixtures.INVESTIGATOR_2) { cases.create(newCaseRequest()).id } }
        val wanted = mine + foreign

        assertEquals(wanted.toSet(), asEmployee(TestFixtures.ADMIN) { cases.list(CaseFilter(ids = wanted)).content.map { it.id }.toSet() })
        assertEquals(mine.toSet(), asEmployee(TestFixtures.INVESTIGATOR) { cases.list(CaseFilter(ids = wanted)).content.map { it.id }.toSet() }, "отбор по идентификаторам не открывает чужие дела")
        assertTrue(asEmployee(TestFixtures.INVESTIGATOR_2) { cases.list(CaseFilter(ids = mine)).content.isEmpty() })
    }

    @Test
    fun registryFiltersBySeveralStatuses() {
        val registered = asEmployee(TestFixtures.INVESTIGATOR) { cases.create(newCaseRequest()).id }
        val transferred = asEmployee(TestFixtures.INVESTIGATOR) { caseTransferredToCourt().id }
        val wanted = listOf(registered, transferred)

        val byTwo = asEmployee(TestFixtures.ADMIN) { cases.list(CaseFilter(statusCode = "registered,transferred_to_court", ids = wanted)) }
        assertEquals(wanted.toSet(), byTwo.content.map { it.id }.toSet())
        val byOne = asEmployee(TestFixtures.ADMIN) { cases.list(CaseFilter(statusCode = "transferred_to_court", ids = wanted)) }
        assertEquals(listOf(transferred), byOne.content.map { it.id })
        val onHearing = asEmployee(TestFixtures.ADMIN) { cases.list(CaseFilter(statusCode = "hearing", ids = wanted)) }
        assertTrue(onHearing.content.isEmpty())

        // прокурору те же фильтры применяются к его назначенным делам
        val prosecutor = fixtures.newProsecutor("THEFT")
        asEmployee(TestFixtures.HEAD) { prosecutors.assign(transferred, AssignProsecutorRequest(fixtures.employeeId(prosecutor), "Закрепление за делом")) }
        val inCourt = asEmployee(prosecutor) { cases.list(CaseFilter(statusCode = "transferred_to_court,hearing")) }
        assertEquals(listOf(transferred), inCourt.content.map { it.id })
        val onlyRegistered = asEmployee(prosecutor) { cases.list(CaseFilter(statusCode = "registered")) }
        assertTrue(onlyRegistered.content.isEmpty())
    }

    @Test
    fun personsAreFoundByIdsAndByName() {
        val created = (1..3).map { asEmployee(TestFixtures.INVESTIGATOR) { persons.create(CreatePersonRequest("Отыскин", "Олег", null, null, null, null)).id } }

        assertEquals(created.take(2).toSet(), persons.search(null, PageRequest(), created.take(2)).content.map { it.id }.toSet())
        assertEquals(created.toSet(), persons.search("отыскин", PageRequest()).content.map { it.id }.toSet(), "поиск нечувствителен к регистру")
        assertTrue(persons.search("%", PageRequest()).content.none { it.id in created }, "знак процента ищется как обычный символ")
    }
}
