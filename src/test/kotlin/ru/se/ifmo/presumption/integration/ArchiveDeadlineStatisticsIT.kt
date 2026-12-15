package ru.se.ifmo.presumption.integration

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import ru.se.ifmo.presumption.domain.enums.RoleCode
import ru.se.ifmo.presumption.dto.ArchiveSearchRequest
import ru.se.ifmo.presumption.dto.AssignProsecutorRequest
import ru.se.ifmo.presumption.dto.CaseView
import ru.se.ifmo.presumption.dto.ChangeCaseStatusRequest
import ru.se.ifmo.presumption.dto.CreateDeadlineRequest
import ru.se.ifmo.presumption.dto.PageRequest
import ru.se.ifmo.presumption.dto.RegisterVerdictRequest
import ru.se.ifmo.presumption.dto.StatisticsView
import ru.se.ifmo.presumption.dto.UpdateCaseRequest
import ru.se.ifmo.presumption.exception.ForbiddenException
import ru.se.ifmo.presumption.exception.ValidationException
import ru.se.ifmo.presumption.service.ArchiveService
import ru.se.ifmo.presumption.service.DeadlineService
import ru.se.ifmo.presumption.service.ProsecutorService
import ru.se.ifmo.presumption.service.StatisticsService
import ru.se.ifmo.presumption.service.VerdictService
import ru.se.ifmo.presumption.dbfn.DeadlineProcedureRepository
import ru.se.ifmo.presumption.support.TestFixtures
import ru.se.ifmo.presumption.support.WithEmployee
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/**
 * Поиск по архиву (FR-20): выполняет функция этапа 2 `fn_search_archive` со всеми фильтрами.
 * По умолчанию тесты идут от имени администратора — он видит все дела.
 */
@WithEmployee(TestFixtures.ADMIN)
class ArchiveSearchIT : ScenarioTest() {

    @Autowired
    lateinit var archive: ArchiveService

    @Autowired
    lateinit var verdicts: VerdictService

    @Autowired
    lateinit var prosecutors: ProsecutorService

    /**
     * Регистрирует приговор по делу от имени заданного судьи: функция этапа 2 сразу завершает дело и архивирует его.
     * Дело ведёт [investigatorLogin]; прокурор [prosecutorLogin] назначается до приговора, как в настоящем деле.
     */
    private fun archivedCase(
        judgeLogin: String,
        outcome: String,
        months: Int?,
        article: String,
        investigatorLogin: String = TestFixtures.INVESTIGATOR,
        prosecutorLogin: String? = null,
    ): CaseView {
        val case = asEmployee(investigatorLogin) {
            val created = cases.create(newCaseRequest())
            cases.changeStatus(created.id, ChangeCaseStatusRequest("investigation"))
            cases.changeStatus(created.id, ChangeCaseStatusRequest("transferred_to_court"))
            cases.update(created.id, UpdateCaseRequest(article, "THEFT", null, null, null))
            cases.getCard(created.id).case
        }
        if (prosecutorLogin != null) {
            asEmployee(TestFixtures.HEAD) {
                prosecutors.assign(case.id, AssignProsecutorRequest(fixtures.employeeId(prosecutorLogin), "Закрепление за делом"))
            }
        }
        return asEmployee(judgeLogin) {
            cases.changeStatus(case.id, ChangeCaseStatusRequest("hearing"))
            verdicts.register(
                case.id,
                RegisterVerdictRequest(LocalDate.now(), outcome, "Итог по делу", if (outcome == "conviction") "Наказание" else null, months),
                null,
            )
            cases.getCard(case.id).case
        }
    }

    @Test
    fun searchCombinesAllFilters() {
        val judge = fixtures.newEmployee(setOf(RoleCode.JUDGE))
        val judgeId = fixtures.employeeId(judge)
        val conviction = archivedCase(judge, "conviction", 24, "105.1")
        val acquittal = archivedCase(judge, "acquittal", null, "106.2")
        val longTerm = archivedCase(judge, "conviction", 60, "107.3")

        val byTerm = archive.search(ArchiveSearchRequest(judgeId = judgeId, minMonths = 12, maxMonths = 36)).content
        assertTrue(byTerm.any { it.caseId == conviction.id }, "дело со сроком 24 месяца попадает в диапазон")
        assertTrue(byTerm.none { it.caseId == longTerm.id })
        assertTrue(byTerm.none { it.caseId == acquittal.id })
        assertTrue(byTerm.all { it.imprisonmentMonths in 12..36 }, "каждая строка удовлетворяет фильтру по сроку")

        val byArticle = archive.search(ArchiveSearchRequest(judgeId = judgeId, articleCode = "105.1")).content
        assertEquals(listOf(conviction.id), byArticle.map { it.caseId })

        val byOutcome = archive.search(ArchiveSearchRequest(judgeId = judgeId, outcome = "acquittal")).content
        assertTrue(byOutcome.any { it.caseId == acquittal.id })
        assertTrue(byOutcome.all { it.outcome == "acquittal" && it.imprisonmentMonths == null })

        val combined = archive.search(
            ArchiveSearchRequest(judgeId = judgeId, year = LocalDate.now().year, outcome = "conviction", minMonths = 12, maxMonths = 36),
        ).content
        assertEquals(listOf(conviction.id), combined.map { it.caseId }, "фильтры применяются одновременно")

        val empty = archive.search(ArchiveSearchRequest(minMonths = 100_000))
        assertTrue(empty.content.isEmpty())
        assertEquals(0, empty.totalElements)

        // Из результата открывается карточка дела
        val opened = asEmployee(TestFixtures.JUDGE) { cases.getCard(byTerm.first { it.caseId == conviction.id }.caseId).case }
        assertEquals(conviction.caseNumber, opened.caseNumber)
    }

    @Test
    fun searchSplitsResultIntoFullPages() {
        val judge = fixtures.newEmployee(setOf(RoleCode.JUDGE))
        val judgeId = fixtures.employeeId(judge)
        val archived = (1..5).map { index -> archivedCase(judge, "conviction", 10 * index, "110.$index") }

        val first = archive.search(ArchiveSearchRequest(judgeId = judgeId, page = 0, size = 2))
        val second = archive.search(ArchiveSearchRequest(judgeId = judgeId, page = 1, size = 2))
        val third = archive.search(ArchiveSearchRequest(judgeId = judgeId, page = 2, size = 2))

        assertEquals(5, first.totalElements, "«всего» считает все найденные дела, а не только страницу")
        assertEquals(3, first.totalPages)
        assertEquals(2, first.content.size)
        assertEquals(2, second.content.size, "страницы заполнены целиком")
        assertEquals(1, third.content.size, "последняя страница содержит остаток")
        val pages = listOf(first, second, third)
        val ids = pages.flatMap { page -> page.content.map { it.caseId } }
        assertEquals(archived.map { it.id }.toSet(), ids.toSet(), "страницы вместе дают все найденные дела")
        assertEquals(ids.size, ids.toSet().size, "строка не попадает на две страницы")
        // порядок тот же, что у функции этапа 2: дата приговора по убыванию, затем номер дела
        val numbers = pages.flatMap { page -> page.content.map { it.caseNumber } }
        assertEquals(numbers.sorted(), numbers)

        val beyond = archive.search(ArchiveSearchRequest(judgeId = judgeId, page = 7, size = 2))
        assertTrue(beyond.content.isEmpty(), "страница за пределами результата пуста")
        assertEquals(5, beyond.totalElements)
        assertEquals(100, archive.search(ArchiveSearchRequest(judgeId = judgeId, size = 5_000)).size, "размер страницы ограничен ста записями")
    }

    @Test
    fun searchShowsOnlyCasesTheEmployeeMayRead() {
        val judge = fixtures.newEmployee(setOf(RoleCode.JUDGE))
        val article = "108.4"
        val mine = archivedCase(judge, "conviction", 18, article)

        // Чужой следователь не находит дело в поиске и не читает его по идентификатору
        val foreign = asEmployee(TestFixtures.INVESTIGATOR_2) { archive.search(ArchiveSearchRequest(articleCode = article)).content }
        assertTrue(foreign.isEmpty(), "результаты поиска ограничены полномочиями сотрудника")
        asEmployee(TestFixtures.INVESTIGATOR_2) {
            assertThrows(ForbiddenException::class.java) { archive.getByCase(mine.id) }
            assertThrows(ForbiddenException::class.java) { verdicts.getByCase(mine.id) }
        }

        // Следователь, который ведёт дело, и судья видят его
        val own = asEmployee(TestFixtures.INVESTIGATOR) { archive.search(ArchiveSearchRequest(articleCode = article)).content }
        val byJudge = asEmployee(judge) { archive.search(ArchiveSearchRequest(articleCode = article)).content }
        assertTrue(own.any { it.caseId == mine.id })
        assertTrue(byJudge.any { it.caseId == mine.id })
        assertEquals(mine.id, asEmployee(TestFixtures.INVESTIGATOR) { archive.getByCase(mine.id) }?.caseId)
    }

    @Test
    fun searchCountsOnlyCasesTheEmployeeMayRead() {
        val judge = fixtures.newEmployee(setOf(RoleCode.JUDGE))
        val judgeId = fixtures.employeeId(judge)
        val prosecutor = fixtures.newProsecutor("THEFT")
        val mine = (1..3).map { index -> archivedCase(judge, "conviction", 12, "111.$index") }
        // два дела ведёт другой следователь, у одного из них назначен прокурор
        val foreign = (1..2).map { index -> archivedCase(judge, "conviction", 12, "112.$index", TestFixtures.INVESTIGATOR_2) }
        val withProsecutor = archivedCase(judge, "conviction", 12, "113.1", TestFixtures.INVESTIGATOR_2, prosecutor)

        // Следователь: страница заполнена целиком, а «всего» и число страниц считают только его дела
        val own = asEmployee(TestFixtures.INVESTIGATOR) { archive.search(ArchiveSearchRequest(judgeId = judgeId, size = 2)) }
        assertEquals(3, own.totalElements, "«всего» не учитывает чужие дела")
        assertEquals(2, own.totalPages)
        assertEquals(2, own.content.size, "страница не пустует из-за отсеянных чужих дел")
        assertTrue(mine.map { it.id }.containsAll(own.content.map { it.caseId }))

        val other = asEmployee(TestFixtures.INVESTIGATOR_2) { archive.search(ArchiveSearchRequest(judgeId = judgeId)) }
        assertEquals((foreign + withProsecutor).map { it.id }.toSet(), other.content.map { it.caseId }.toSet())
        assertEquals(3, other.totalElements)

        // Прокурор видит только назначенное ему дело
        val assigned = asEmployee(prosecutor) { archive.search(ArchiveSearchRequest(judgeId = judgeId)) }
        assertEquals(listOf(withProsecutor.id), assigned.content.map { it.caseId })
        assertEquals(1, assigned.totalElements)

        // Прокурор без назначений по этому фильтру не получает ни строки
        val none = asEmployee(TestFixtures.PROSECUTOR) { archive.search(ArchiveSearchRequest(judgeId = judgeId)) }
        assertTrue(none.content.isEmpty())
        assertEquals(0, none.totalElements)

        assertEquals(6, asEmployee(judge) { archive.search(ArchiveSearchRequest(judgeId = judgeId)).totalElements }, "судья видит все шесть дел")
    }

    @Test
    fun searchRejectsContradictoryRange() {
        assertThrows(ValidationException::class.java) { archive.search(ArchiveSearchRequest(minMonths = 36, maxMonths = 12)) }
    }
}

/** Контрольные сроки (FR-06): напоминания создаёт процедура этапа 2 `pr_generate_deadline_notifications`. */
class DeadlineIT : ScenarioTest() {

    @Autowired
    lateinit var deadlines: DeadlineService

    @Autowired
    lateinit var procedure: DeadlineProcedureRepository

    @Test
    fun procedureCreatesReminderAndOverdueNoticeOnce() {
        val caseId = asEmployee(TestFixtures.INVESTIGATOR) { cases.create(newCaseRequest()).id }
        val soon = asEmployee(TestFixtures.INVESTIGATOR) {
            deadlines.create(caseId, CreateDeadlineRequest("investigation", Instant.now().plus(Duration.ofDays(2)), "Подготовить материалы"))
        }
        val late = asEmployee(TestFixtures.INVESTIGATOR) {
            deadlines.create(caseId, CreateDeadlineRequest("hearing_preparation", Instant.now().minus(Duration.ofDays(1)), "Уведомить стороны"))
        }

        // Два запуска подряд: повторных уведомлений быть не должно
        repeat(2) { procedure.generateNotifications() }

        val statuses = asEmployee(TestFixtures.INVESTIGATOR) { deadlines.listByCase(caseId, PageRequest()).content }.associate { it.id to it.status }
        assertEquals("open", statuses[soon.id])
        assertEquals("overdue", statuses[late.id], "просроченный срок отмечен процедурой")

        val rows = jdbc.queryForList("select deadline_id, recipient_employee_id, subject from notifications where deadline_id in (?, ?)", soon.id, late.id)
        assertEquals(2, rows.size, "по одному уведомлению на срок")
        assertEquals(setOf("Приближается процессуальный срок", "Нарушен процессуальный срок"), rows.map { it["subject"] }.toSet())
        assertTrue(rows.all { it["recipient_employee_id"] == fixtures.employeeId(TestFixtures.INVESTIGATOR) }, "уведомление приходит ответственному следователю")

        assertEquals("completed", asEmployee(TestFixtures.INVESTIGATOR) { deadlines.complete(late.id) }.status)
    }
}

/** Статистика по судьям (FR-21). */
class StatisticsIT : ScenarioTest() {

    @Autowired
    lateinit var statistics: StatisticsService

    @Autowired
    lateinit var verdicts: VerdictService

    @Test
    fun statisticsCountsSharesAndAverageTerm() {
        val judge = fixtures.newEmployee(setOf(RoleCode.JUDGE))
        val judgeId = fixtures.employeeId(judge)

        fun case(): CaseView = asEmployee(TestFixtures.CLERK) {
            val c = caseTransferredToCourt()
            cases.changeStatus(c.id, ChangeCaseStatusRequest("hearing"))
            cases.getCard(c.id).case
        }
        fun verdict(caseId: Long, outcome: String, months: Int?) = asEmployee(judge) {
            verdicts.register(caseId, RegisterVerdictRequest(LocalDate.now(), outcome, "Итог", if (outcome == "conviction") "Наказание" else null, months), null)
        }
        verdict(case().id, "conviction", 24)
        verdict(case().id, "conviction", 60)
        verdict(case().id, "acquittal", null)
        verdict(case().id, "conviction", null) // обвинительный приговор без срока лишения свободы

        val summary: StatisticsView = statistics.summary(LocalDate.now().minusDays(1), LocalDate.now().plusDays(1))
        val row = summary.judges.first { it.judgeId == judgeId }
        assertEquals(4, row.cases)
        assertEquals(3, row.convictions)
        assertEquals(1, row.acquittals)
        assertEquals(0.75, row.convictionShare!!, 1e-9)
        assertEquals(0.25, row.acquittalShare!!, 1e-9)
        assertEquals(42.0, row.averageImprisonmentMonths!!, 1e-9, "средний срок — только по приговорам с назначенным сроком")
        assertEquals(0.0, row.dismissalShare!!, 1e-9)
        assertTrue(summary.totalCases >= 4)
    }

    @Test
    fun statisticsRejectsInvertedPeriod() {
        assertThrows(ValidationException::class.java) { statistics.summary(LocalDate.now(), LocalDate.now().minusDays(1)) }
    }
}
