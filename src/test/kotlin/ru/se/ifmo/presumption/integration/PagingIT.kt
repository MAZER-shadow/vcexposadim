package ru.se.ifmo.presumption.integration

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import ru.se.ifmo.presumption.dbfn.DeadlineProcedureRepository
import ru.se.ifmo.presumption.domain.enums.RoleCode
import ru.se.ifmo.presumption.dto.AssignProsecutorRequest
import ru.se.ifmo.presumption.dto.AuditFilter
import ru.se.ifmo.presumption.dto.CaseFilter
import ru.se.ifmo.presumption.dto.CreateDeadlineRequest
import ru.se.ifmo.presumption.dto.CreatePersonRequest
import ru.se.ifmo.presumption.dto.HearingFilter
import ru.se.ifmo.presumption.dto.PageRequest
import ru.se.ifmo.presumption.dto.PageResponse
import ru.se.ifmo.presumption.dto.PlanHearingRequest
import ru.se.ifmo.presumption.service.AccountService
import ru.se.ifmo.presumption.service.AuditService
import ru.se.ifmo.presumption.service.DeadlineService
import ru.se.ifmo.presumption.service.HearingService
import ru.se.ifmo.presumption.service.NotificationService
import ru.se.ifmo.presumption.service.PersonService
import ru.se.ifmo.presumption.service.ProsecutorService
import ru.se.ifmo.presumption.support.TestFixtures
import java.time.Duration
import java.time.Instant

/**
 * Устойчивость постраничного вывода списков, которые не вошли в сценарии своих разделов:
 * реестр, лица, справочник сотрудников и учётные записи, календарь, журнал, уведомления.
 *
 * У каждого постраничного запроса второй ключ сортировки — уникальный идентификатор, поэтому
 * строки с равным первым ключом не повторяются на соседних страницах и не теряются.
 * Записи создаются с равным первым ключом: дела одного дня, тёзки, заседания одного часа.
 */
class PagingIT : ScenarioTest() {

    @Autowired
    lateinit var persons: PersonService

    @Autowired
    lateinit var accounts: AccountService

    @Autowired
    lateinit var prosecutors: ProsecutorService

    @Autowired
    lateinit var hearings: HearingService

    @Autowired
    lateinit var deadlines: DeadlineService

    @Autowired
    lateinit var audit: AuditService

    @Autowired
    lateinit var notifications: NotificationService

    @Autowired
    lateinit var procedure: DeadlineProcedureRepository

    @Test
    fun registryPagesDoNotRepeatCasesOfOneDay() {
        val marker = fixtures.caseNumber().takeLast(6)
        val prosecutor = fixtures.newProsecutor("THEFT", maxActiveCases = 10)
        val investigator = fixtures.employeeId(TestFixtures.INVESTIGATOR)
        // пять дел одного дня: дата регистрации равна, порядок задаёт идентификатор
        val created = (1..5).map { index ->
            asEmployee(TestFixtures.ADMIN) { cases.create(newCaseRequest(number = "PAGE-$marker-$index", investigatorId = investigator)).id }
        }
        val prosecutorId = fixtures.employeeId(prosecutor)
        created.forEach { caseId ->
            asEmployee(TestFixtures.HEAD) { prosecutors.assign(caseId, AssignProsecutorRequest(prosecutorId, "Закрепление за делом")) }
        }

        fun pageOf(index: Int) = CaseFilter(query = marker, page = index, size = 2)

        val forAdmin = asEmployee(TestFixtures.ADMIN) { readPages(5, 2) { cases.list(pageOf(it)) } }
        assertEquals(created.reversed(), forAdmin.map { it.id }, "свежие сверху; тёзки по дате не повторяются")

        // реестр прокурора отбирается в памяти — тем же порядком и без повторов
        val forProsecutor = asEmployee(prosecutor) { readPages(5, 2) { cases.list(pageOf(it)) } }
        assertEquals(created.reversed(), forProsecutor.map { it.id })
    }

    @Test
    fun personsPagesDoNotLoseNamesakes() {
        val lastName = "Тёзкин" + fixtures.caseNumber().takeLast(3)
        val created = (1..5).map { asEmployee(TestFixtures.INVESTIGATOR) { persons.create(CreatePersonRequest(lastName, "Тимофей", null, null, null, null)).id } }

        val found = readPages(5, 2) { persons.search(lastName, PageRequest(it, 2)) }
        assertEquals(created, found.map { it.id }, "у пяти тёзок порядок задаёт идентификатор: каждая на одной странице")
    }

    @Test
    fun employeeListsOrderNamesakesById() {
        val lastName = "Тёзкин" + fixtures.caseNumber().takeLast(3)
        val created = fixtures.newNamesakes(5, setOf(RoleCode.JUDGE), lastName).map { fixtures.employeeId(it) }

        val directory = readPages(5, 2) { accounts.listActive(PageRequest(it, 2), lastName) }
        assertEquals(created, directory.map { it.id }, "справочник для форм: строка с тёзками не повторяется между страницами")
        val accountsList = asEmployee(TestFixtures.ADMIN) { readPages(5, 2) { accounts.list(PageRequest(it, 2), lastName) } }
        assertEquals(created, accountsList.map { it.id }, "учётные записи — тем же порядком")
    }

    @Test
    fun calendarPagesDoNotRepeatHearingsOfOneHour() {
        val clerk = fixtures.newEmployee(setOf(RoleCode.COURT_CLERK))
        val secondJudge = fixtures.newEmployee(setOf(RoleCode.JUDGE))
        fun room(name: String): Long = jdbc.queryForObject("select courtroom_id from courtrooms where name = ?", Long::class.java, name)!!
        val firstSlot = Instant.now().plus(Duration.ofDays(600)) // далеко в будущем: не пересекается со слотами тестов заседаний
        val casesInCourt = (1..3).map { caseTransferredToCourt().id }
        // два заседания в один час — у разных судей и в разных залах; третье час спустя
        val slots = listOf(firstSlot, firstSlot, firstSlot.plusSeconds(3600))
        val judgeOf = listOf(TestFixtures.JUDGE, secondJudge, TestFixtures.JUDGE)
        val roomOf = listOf("Зал № 101", "Зал № 204", "Зал № 101")
        val planned = slots.indices.map { index ->
            asEmployee(clerk) {
                hearings.plan(
                    PlanHearingRequest(casesInCourt[index], fixtures.employeeId(judgeOf[index]), room(roomOf[index]), slots[index], slots[index].plusSeconds(1800)),
                ).id
            }
        }

        val period = HearingFilter(from = firstSlot.minusSeconds(60), to = firstSlot.plusSeconds(7200))
        val found = asEmployee(clerk) { readPages(3, 1) { hearings.calendar(period.copy(page = it, size = 1)) } }
        assertEquals(planned.toSet(), found.map { it.id }.toSet())
        assertEquals(listOf(planned[0], planned[1]), found.take(2).map { it.id }, "заседания одного часа идут по идентификатору")
    }

    @Test
    fun journalPagesDoNotRepeatEntriesOfOneObject() {
        val caseId = caseTransferredToCourt().id
        // создание дела и две смены стадии — три записи журнала об одном деле
        val history = AuditFilter(entityName = "criminal_cases", entityId = caseId, page = 0, size = 1)

        val entries = asEmployee(TestFixtures.INVESTIGATOR) { readPages(3, 1) { audit.list(history.copy(page = it)) } }
        assertEquals(listOf("UPDATE", "UPDATE", "INSERT"), entries.map { it.actionCode }, "по одной записи на странице, свежие сверху")
    }

    @Test
    fun unreadListsRespectPagingAndCounters() {
        val clerk = fixtures.newEmployee(setOf(RoleCode.COURT_CLERK))
        val room = jdbc.queryForObject("select courtroom_id from courtrooms where name = ?", Long::class.java, "Зал № 101")!!
        val slot = Instant.now().plus(Duration.ofDays(620))
        // три запланированных заседания — три уведомления секретарю, который их планирует
        repeat(3) { index ->
            val start = slot.plusSeconds(index * 3600L)
            asEmployee(clerk) {
                hearings.plan(PlanHearingRequest(caseTransferredToCourt().id, fixtures.employeeId(TestFixtures.JUDGE), room, start, start.plusSeconds(1800)))
            }
        }
        assertEquals(3L, asEmployee(clerk) { notifications.unreadCount() }, "значок считает непрочитанные до прочтения")
        val all = asEmployee(clerk) { readPages(3, 2) { notifications.myNotifications(false, PageRequest(it, 2)) } }
        assertEquals(3, all.map { it.id }.toSet().size)

        // одно уведомление прочтено: непрочитанные режутся уже без него, «всего» и счётчики — два
        val read = all.first().id
        asEmployee(clerk) { notifications.markNotificationRead(read) }
        val unread = asEmployee(clerk) { readPages(2, 1) { notifications.myNotifications(true, PageRequest(it, 1)) } }
        assertEquals((all.map { it.id } - read).toSet(), unread.map { it.id }.toSet())
        val beyond = asEmployee(clerk) { notifications.myNotifications(true, PageRequest(4, 1)) }
        assertTrue(beyond.content.isEmpty(), "за последней страницей непрочитанных записей нет")
        assertEquals(2L, beyond.totalElements, "«всего» за пределами страниц не меняется")
        assertEquals(2L, asEmployee(clerk) { notifications.unreadNotificationCount() })
        assertEquals(0L, asEmployee(clerk) { notifications.unreadAlertCount() }, "уведомлений о сроках секретарю не приходило")
        assertEquals(2L, asEmployee(clerk) { notifications.unreadCount() }, "значок считает непрочитанные обоих видов")

        // напоминания о сроках: у нового следователя три срока в пределах трёх дней — по уведомлению на срок
        val investigator = fixtures.newEmployee(setOf(RoleCode.INVESTIGATOR))
        val caseId = asEmployee(investigator) { cases.create(newCaseRequest()).id }
        listOf("investigation", "hearing_preparation", "expertise").forEachIndexed { index, type ->
            asEmployee(investigator) { deadlines.create(caseId, CreateDeadlineRequest(type, Instant.now().plus(Duration.ofDays(1L + index)), "Шаг $index")) }
        }
        procedure.generateNotifications()
        val alerts = asEmployee(investigator) { readPages(3, 2) { notifications.myAlerts(true, PageRequest(it, 2)) } }
        assertEquals(3, alerts.map { it.id }.toSet().size)

        asEmployee(investigator) { notifications.markAlertRead(alerts.first().id) }
        val unreadAlerts = asEmployee(investigator) { readPages(2, 1) { notifications.myAlerts(true, PageRequest(it, 1)) } }
        assertEquals((alerts.map { it.id } - alerts.first().id).toSet(), unreadAlerts.map { it.id }.toSet())
        assertEquals(2L, asEmployee(investigator) { notifications.unreadAlertCount() })
        assertEquals(0L, asEmployee(investigator) { notifications.unreadNotificationCount() }, "уведомлений о заседаниях следователю не приходило")
        assertEquals(2L, asEmployee(investigator) { notifications.unreadCount() })
    }

    /**
     * Читает список всеми страницами по [size] и проверяет, что «всего» и число страниц совпадают с [total],
     * а страницы вместе дают ровно [total] записей. Наличие повторов проверяет сам тест — по идентификаторам.
     */
    private fun <T : Any> readPages(total: Int, size: Int, load: (Int) -> PageResponse<T>): List<T> {
        val first = load(0)
        assertEquals(total.toLong(), first.totalElements, "«всего» совпадает с числом созданных записей")
        assertEquals((total + size - 1) / size, first.totalPages, "число страниц сходится с размером страницы")
        val rows = (listOf(first) + (1 until first.totalPages).map { load(it) }).flatMap { it.content }
        assertEquals(total, rows.size, "страницы вместе дают все записи — без повторов и потерь")
        return rows
    }
}
