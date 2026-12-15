package ru.se.ifmo.presumption.integration

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.dao.DataAccessException
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.mock.web.MockMultipartFile
import org.springframework.security.access.AccessDeniedException
import ru.se.ifmo.presumption.domain.enums.CaseStatusCode
import ru.se.ifmo.presumption.dto.AttendanceRequest
import ru.se.ifmo.presumption.dto.CancelHearingRequest
import ru.se.ifmo.presumption.dto.ChangeCaseStatusRequest
import ru.se.ifmo.presumption.dto.CreatePersonRequest
import ru.se.ifmo.presumption.dto.HearingFilter
import ru.se.ifmo.presumption.dto.HearingResultRequest
import ru.se.ifmo.presumption.dto.HearingView
import ru.se.ifmo.presumption.dto.LinkPersonRequest
import ru.se.ifmo.presumption.dto.PageRequest
import ru.se.ifmo.presumption.dto.PlanHearingRequest
import ru.se.ifmo.presumption.dto.RescheduleHearingRequest
import ru.se.ifmo.presumption.exception.BusinessRuleException
import ru.se.ifmo.presumption.exception.ValidationException
import ru.se.ifmo.presumption.service.HearingService
import ru.se.ifmo.presumption.service.PersonService
import ru.se.ifmo.presumption.support.TestFixtures
import ru.se.ifmo.presumption.support.WithEmployee
import java.sql.Timestamp
import java.time.Duration
import java.time.Instant
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Заседания (UC-5): планирование, конфликты расписания, уведомления, явка и результат.
 * Планирование выполняет функция этапа 2 `fn_plan_hearing` — она создаёт заседание,
 * участников и уведомления лицам. Пересечения по судье и залу отклоняют ограничения этапа 2
 * `ex_hearing_judge_time` и `ex_hearing_room_time` (EXCLUDE USING gist).
 */
@WithEmployee(TestFixtures.CLERK)
class HearingIT : ScenarioTest() {

    @Autowired
    lateinit var hearings: HearingService

    @Autowired
    lateinit var persons: PersonService

    private fun courtroom(name: String) = jdbc.queryForObject("select courtroom_id from courtrooms where name = ?", Long::class.java, name)!!

    /** Уникальный момент в будущем: каждому вызову — свой день, чтобы тесты не пересекались по судье и залу. */
    private fun futureSlot(): Instant = Instant.now().plus(Duration.ofDays(30)).plusSeconds(NEXT_DAY.getAndIncrement() * Duration.ofDays(1).seconds)

    private fun planHearing(caseId: Long, judge: String = TestFixtures.JUDGE, room: String = "Зал № 101", start: Instant = futureSlot()): HearingView =
        hearings.plan(PlanHearingRequest(caseId, fixtures.employeeId(judge), courtroom(room), start, start.plusSeconds(3600)))

    /** Число уведомлений сотрудников, связанных с делом. */
    private fun notificationCount(caseId: Long): Long =
        jdbc.queryForObject(
            "select count(*) from user_notification n join hearings h on h.hearing_id = n.hearing_id where h.case_id = ?",
            Long::class.java,
            caseId,
        ) ?: 0L

    /** Текст ошибки СУБД вместе с причинами: в нём ищется сообщение функции или триггера. */
    private fun messageOf(error: Throwable): String =
        generateSequence<Throwable>(error) { it.cause }.mapNotNull { it.message }.joinToString(" | ")

    @Test
    fun clerkPlansHearingParticipantsAreCopiedAndEmployeesAreNotified() {
        val case = caseTransferredToCourt()
        val personId = asEmployee(TestFixtures.INVESTIGATOR) {
            val person = persons.create(CreatePersonRequest("Свидетелев", "Иван", null, null, null, null))
            persons.linkToCase(case.id, LinkPersonRequest(person.id, "witness"))
            person.id
        }

        val hearing = planHearing(case.id)
        assertEquals("scheduled", hearing.status)
        assertEquals(listOf(personId), hearing.participants.map { it.personId }, "участники — лица дела")
        assertEquals("hearing", cases.getCard(case.id).case.statusCode, "дело перешло к судебному рассмотрению")

        // Уведомление лицу создаёт функция этапа 2
        val personNotices = jdbc.queryForList("select recipient_person_id from notifications where hearing_id = ?", hearing.id)
        assertEquals(listOf(personId), personNotices.map { it["recipient_person_id"] as Long }, "уведомление участнику (FR-17)")

        val rows = jdbc.queryForList("select recipient_employee_id, event_type from user_notification where hearing_id = ?", hearing.id)
        assertEquals(
            setOf(fixtures.employeeId(TestFixtures.JUDGE), fixtures.employeeId(TestFixtures.CLERK), fixtures.employeeId(TestFixtures.INVESTIGATOR)),
            rows.map { it["recipient_employee_id"] as Long }.toSet(),
            "уведомления получили судья, секретарь и следователь (FR-17)",
        )
        assertTrue(rows.all { it["event_type"] == "HEARING_CREATED" })
    }

    @Test
    fun planHearingFunctionChecksTimeAndCreatorRole() {
        val case = caseTransferredToCourt()
        val start = futureSlot()
        val judge = fixtures.employeeId(TestFixtures.JUDGE)
        val clerk = fixtures.employeeId(TestFixtures.CLERK)
        val room = courtroom("Зал № 101")

        // Функция этапа 2 сама проверяет, кто планирует: от имени судьи
        val byJudge = assertThrows(DataAccessException::class.java) {
            jdbc.queryForObject(
                "select fn_plan_hearing(?, ?, ?, ?, ?, ?)",
                Long::class.java, case.id, judge, room, Timestamp.from(start), Timestamp.from(start.plusSeconds(3600)), judge,
            )
        }
        assertTrue(messageOf(byJudge).contains("секретарь суда или администратор"), messageOf(byJudge))

        // И проверяет время: заседание в прошлом
        val past = Instant.now().minus(Duration.ofMinutes(30))
        val inThePast = assertThrows(DataAccessException::class.java) {
            jdbc.queryForObject(
                "select fn_plan_hearing(?, ?, ?, ?, ?, ?)",
                Long::class.java, case.id, judge, room, Timestamp.from(past), Timestamp.from(past.plusSeconds(3600)), clerk,
            )
        }
        assertTrue(messageOf(inThePast).contains("будущее время"), messageOf(inThePast))

        assertEquals(0L, hearings.listByCase(case.id, PageRequest()).totalElements, "после отказов заседания нет")
        // Слот, который пытались занять, свободен
        assertEquals("scheduled", planHearing(case.id, start = start).status)
    }

    @Test
    fun participantWhoseRoleHasEndedIsNotInvited() {
        val case = caseTransferredToCourt()
        val personIds = asEmployee(TestFixtures.INVESTIGATOR) {
            val current = persons.create(CreatePersonRequest("Действующев", "Лев", null, null, null, null))
            persons.linkToCase(case.id, LinkPersonRequest(current.id, "witness"))
            val former = persons.create(CreatePersonRequest("Бывшев", "Марк", null, null, null, null))
            persons.linkToCase(case.id, LinkPersonRequest(former.id, "witness"))
            listOf(current.id, former.id)
        }
        // Участие второго лица в деле закончилось до даты заседания
        jdbc.update(
            "update case_persons set valid_from = current_date - 10, valid_to = current_date - 1 where case_id = ? and person_id = ?",
            case.id, personIds[1],
        )

        val hearing = planHearing(case.id)
        assertEquals(listOf(personIds[0]), hearing.participants.map { it.personId }, "приглашаются лица с действующей ролью")
        assertEquals(
            1L,
            jdbc.queryForObject("select count(*) from notifications where hearing_id = ?", Long::class.java, hearing.id),
            "уведомление ушло только действующему участнику",
        )
    }

    @Test
    fun twoParallelHearingsForTheSameJudgeGiveOneSuccessAndOneConflict() {
        val first = caseTransferredToCourt()
        val second = caseTransferredToCourt()
        val start = futureSlot()
        val ready = CountDownLatch(2)
        val go = CountDownLatch(1)

        fun attempt(caseId: Long): Callable<Boolean> = Callable {
            SecurityContextHolder.setContext(security.contextFor(TestFixtures.CLERK))
            ready.countDown()
            go.await(5, TimeUnit.SECONDS)
            try {
                planHearing(caseId, start = start)
                true
            } catch (e: BusinessRuleException) {
                false
            }
        }

        val pool = Executors.newFixedThreadPool(2)
        try {
            val a = pool.submit(attempt(first.id))
            val b = pool.submit(attempt(second.id))
            assertTrue(ready.await(5, TimeUnit.SECONDS), "оба потока стартовали")
            go.countDown()
            val outcomes = listOf(a.get(30, TimeUnit.SECONDS), b.get(30, TimeUnit.SECONDS))
            assertEquals(1, outcomes.count { it }, "ровно одно заседание прошло: EXCLUDE учитывает и незафиксированную строку (NFR-05)")
            assertEquals(1, outcomes.count { !it }, "второе получило отказ")
        } finally {
            pool.shutdownNow()
        }
        assertEquals(
            1L,
            hearings.listByCase(first.id, PageRequest()).totalElements + hearings.listByCase(second.id, PageRequest()).totalElements,
            "в базе одно заседание на это время",
        )
    }

    @Test
    fun judgeConflictIsRejectedAndNothingIsSaved() {
        val first = caseTransferredToCourt()
        val second = caseTransferredToCourt()
        val start = futureSlot()
        planHearing(first.id, start = start)

        val error = assertThrows(BusinessRuleException::class.java) {
            planHearing(second.id, room = "Зал № 204", start = start.plusSeconds(1800))
        }
        assertTrue(error.message.contains("Судья уже занят"), error.message)
        assertEquals(0L, hearings.listByCase(second.id, PageRequest()).totalElements, "заседание не создано")
        assertEquals(0L, notificationCount(second.id), "транзакция откатилась — уведомления не созданы (NFR-05)")
        assertEquals("transferred_to_court", cases.getCard(second.id).case.statusCode, "статус дела не изменился")
    }

    @Test
    fun roomConflictIsRejectedAndCancelledHearingFreesTheSlot() {
        val first = caseTransferredToCourt()
        val second = caseTransferredToCourt()
        val start = futureSlot()
        val occupying = planHearing(first.id, start = start)

        val error = assertThrows(BusinessRuleException::class.java) {
            planHearing(second.id, judge = TestFixtures.JUDGE_2, start = start.plusSeconds(1800))
        }
        assertTrue(error.message.contains("Зал уже занят"), error.message)

        val cancelled = hearings.cancel(occupying.id, CancelHearingRequest("Судья заболел"))
        assertEquals("cancelled", cancelled.status)

        val replanned = planHearing(second.id, judge = TestFixtures.JUDGE_2, start = start.plusSeconds(1800))
        assertEquals("scheduled", replanned.status, "после отмены слот свободен")
    }

    @Test
    fun rescheduleKeepsHistoryAndNotifiesWithoutDuplicates() {
        val case = caseTransferredToCourt()
        val hearing = planHearing(case.id)
        val newStart = futureSlot()

        val rescheduled = hearings.reschedule(hearing.id, RescheduleHearingRequest(newStart, newStart.plusSeconds(3600), null, "Судья занят"))
        assertEquals("postponed", rescheduled.status)
        assertEquals(newStart, rescheduled.startsAt)

        val rows = jdbc.queryForList("select recipient_employee_id, event_type from user_notification where hearing_id = ?", hearing.id)
        assertEquals(setOf("HEARING_CREATED", "HEARING_RESCHEDULED"), rows.map { it["event_type"] }.toSet())
        assertEquals(rows.size, rows.map { it["recipient_employee_id"] to it["event_type"] }.distinct().size, "дублей уведомлений нет")

        // Перенос на время занятого зала отклоняется
        val other = caseTransferredToCourt()
        val otherHearing = planHearing(other.id, judge = TestFixtures.JUDGE_2, start = newStart.plusSeconds(7200))
        val error = assertThrows(BusinessRuleException::class.java) {
            hearings.reschedule(otherHearing.id, RescheduleHearingRequest(newStart, newStart.plusSeconds(3600)))
        }
        assertTrue(error.message.contains("занят"), error.message)
    }

    @Test
    fun attendanceAndResultAreRecorded() {
        val case = caseTransferredToCourt()
        val personId = asEmployee(TestFixtures.INVESTIGATOR) {
            val person = persons.create(CreatePersonRequest("Потерпевцев", "Пётр", null, null, null, null))
            persons.linkToCase(case.id, LinkPersonRequest(person.id, "victim"))
            person.id
        }
        val hearing = planHearing(case.id)

        val confirmed = hearings.recordAttendance(hearing.id, personId, AttendanceRequest("confirmed"))
        assertEquals("confirmed", confirmed.participants.first().attendanceStatus)
        assertNotNull(confirmed.participants.first().responseAt)

        assertThrows(ValidationException::class.java) { hearings.recordAttendance(hearing.id, personId, AttendanceRequest("maybe")) }

        val completed = hearings.recordResult(hearing.id, HearingResultRequest("Заседание проведено, слушание окончено"))
        assertEquals("completed", completed.status)
        assertEquals("Заседание проведено, слушание окончено", completed.resultSummary)

        // Из проведённого заседания уже нельзя выйти в другой статус
        assertThrows(BusinessRuleException::class.java) { hearings.cancel(hearing.id, CancelHearingRequest()) }
    }

    @Test
    fun hearingCannotBePlannedForCaseOutsideCourtOrInThePast() {
        val case = asEmployee(TestFixtures.INVESTIGATOR) {
            val created = cases.create(newCaseRequest())
            cases.changeStatus(created.id, ChangeCaseStatusRequest(CaseStatusCode.INVESTIGATION.code)).id
        }
        val notInCourt = assertThrows(BusinessRuleException::class.java) { planHearing(case) }
        assertTrue(notInCourt.message.contains("переданного в суд"), notInCourt.message)

        val inCourt = caseTransferredToCourt()
        val past = Instant.now().minus(Duration.ofMinutes(30))
        val inThePast = assertThrows(BusinessRuleException::class.java) { planHearing(inCourt.id, start = past) }
        assertTrue(inThePast.message.contains("будущее"), inThePast.message)
    }

    @Test
    fun calendarFiltersByJudgeAndRoom() {
        val case = caseTransferredToCourt()
        val hearing = planHearing(case.id)
        val byJudge = hearings.calendar(HearingFilter(judgeId = fixtures.employeeId(TestFixtures.JUDGE), size = 1000)).content
        val otherRoom = hearings.calendar(HearingFilter(courtroomId = courtroom("Зал № 204"), size = 1000)).content

        assertTrue(byJudge.any { it.id == hearing.id })
        assertTrue(otherRoom.none { it.id == hearing.id }, "фильтр по залу не показывает заседание в другом зале")
        assertNotEquals(0, byJudge.size)
    }

    @Test
    fun calendarFiltersByStatusAndRejectsUnknownStatus() {
        val case = caseTransferredToCourt()
        val hearing = planHearing(case.id)
        hearings.cancel(hearing.id, CancelHearingRequest("Отменено для проверки фильтра"))

        val cancelled = hearings.calendar(HearingFilter(status = "cancelled", size = 1000)).content
        val scheduled = hearings.calendar(HearingFilter(status = "scheduled", size = 1000)).content
        assertTrue(cancelled.any { it.id == hearing.id })
        assertTrue(scheduled.none { it.id == hearing.id }, "отменённое заседание не попадает в выборку запланированных")

        val error = assertThrows(ValidationException::class.java) { hearings.calendar(HearingFilter(status = "unknown", size = 10)) }
        assertTrue(error.message.contains("Неизвестное состояние заседания"), error.message)
    }

    @WithEmployee(TestFixtures.INVESTIGATOR)
    @Test
    fun investigatorCalendarFiltersByStatus() {
        // Следователь видит только свои дела: для него та же выборка собирается в памяти
        val case = caseTransferredToCourt()
        val hearing = asEmployee(TestFixtures.CLERK) {
            val planned = planHearing(case.id)
            hearings.cancel(planned.id, CancelHearingRequest("Отменено"))
        }
        val cancelled = hearings.calendar(HearingFilter(status = "cancelled", size = 1000)).content
        val scheduled = hearings.calendar(HearingFilter(status = "scheduled", size = 1000)).content
        assertTrue(cancelled.any { it.id == hearing.id })
        assertTrue(scheduled.none { it.id == hearing.id }, "отменённое заседание не попадает в выборку запланированных")
    }

    @WithEmployee(TestFixtures.JUDGE)
    @Test
    fun judgeCannotPlanHearingButAttachesDocumentsAndRecordsResult() {
        val case = caseTransferredToCourt()
        assertThrows(AccessDeniedException::class.java) { planHearing(case.id) }

        val hearing = asEmployee(TestFixtures.CLERK) { planHearing(case.id) }
        val withDocument = hearings.attachDocument(hearing.id, MockMultipartFile("file", "protocol.pdf", "application/pdf", "протокол".toByteArray()))
        assertEquals(1, withDocument.documents.size)
        assertEquals("protocol.pdf", withDocument.documents.first().originalName)

        assertEquals("completed", hearings.recordResult(hearing.id, HearingResultRequest("Итог заседания")).status)
    }

    companion object {
        /** Счётчик дней для [futureSlot]: общий для всех тестов класса в одном прогоне. */
        private val NEXT_DAY = AtomicInteger()
    }
}
