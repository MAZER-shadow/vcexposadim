package ru.se.ifmo.presumption.integration

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.dao.DataAccessException
import org.springframework.mock.web.MockMultipartFile
import org.springframework.security.access.AccessDeniedException
import ru.se.ifmo.presumption.dto.CaseView
import ru.se.ifmo.presumption.dto.ChangeCaseStatusRequest
import ru.se.ifmo.presumption.dto.CreatePersonRequest
import ru.se.ifmo.presumption.dto.LinkPersonRequest
import ru.se.ifmo.presumption.dto.PageRequest
import ru.se.ifmo.presumption.dto.RegisterVerdictRequest
import ru.se.ifmo.presumption.exception.ApiException
import ru.se.ifmo.presumption.exception.BusinessRuleException
import ru.se.ifmo.presumption.exception.ValidationException
import ru.se.ifmo.presumption.service.ArchiveService
import ru.se.ifmo.presumption.service.PersonService
import ru.se.ifmo.presumption.service.VerdictService
import ru.se.ifmo.presumption.support.TestFixtures
import ru.se.ifmo.presumption.support.WithEmployee
import java.time.LocalDate

/**
 * Приговор и архив (FR-19, FR-23). Регистрацию выполняет функция этапа 2 `fn_record_verdict`:
 * она сохраняет итоговый приговор, завершает дело и создаёт архивную запись. Роль судьи
 * и дату проверяют функция и триггер этапа 2, архивная запись сверяется с приговором того же дела.
 */
@WithEmployee(TestFixtures.JUDGE)
class VerdictIT : ScenarioTest() {

    @Autowired
    lateinit var verdicts: VerdictService

    @Autowired
    lateinit var archive: ArchiveService

    @Autowired
    lateinit var persons: PersonService

    private val judgeId: Long
        get() = fixtures.employeeId(TestFixtures.JUDGE)

    /** Дело, доведённое до судебного рассмотрения. */
    private fun caseInHearing(): CaseView {
        val case = caseTransferredToCourt()
        return asEmployee(TestFixtures.CLERK) { cases.changeStatus(case.id, ChangeCaseStatusRequest("hearing")) }
    }

    /** Текст ошибки СУБД вместе с причинами: в нём ищется сообщение функции или триггера. */
    private fun messageOf(error: Throwable): String =
        generateSequence<Throwable>(error) { it.cause }.mapNotNull { it.message }.joinToString(" | ")

    @Test
    fun judgeRegistersVerdictFunctionCompletesAndArchivesCase() {
        val case = caseInHearing()

        val verdict = verdicts.register(case.id, RegisterVerdictRequest(LocalDate.now(), "conviction", "Виновен", "2 года лишения свободы", 24), null)
        assertEquals(judgeId, verdict.judgeId, "судья взят из сессии")
        assertTrue(verdict.final)
        assertEquals(24, verdict.imprisonmentMonths)

        val card = cases.getCard(case.id).case
        assertEquals("archived", card.statusCode, "функция этапа 2 завершила дело и перевела его в архив")

        val record = requireNotNull(archive.getByCase(case.id)) { "архивная запись создана той же функцией" }
        assertTrue(record.archiveNumber.matches(Regex("ARC-\\d{4}-\\d{6}")), record.archiveNumber)
        assertEquals(case.id, record.caseId)
        assertEquals(verdict.id, record.verdictId, "архивная запись ссылается на итоговый приговор этого дела")
        assertEquals(judgeId, record.archivedByEmployeeId, "архивную запись подписывает судья, зарегистрировавший приговор")
        assertEquals("Виновен", record.annotation)

        // Обе смены статуса, сделанные функцией, попали в историю
        val history = cases.statusHistory(case.id)
        assertEquals(listOf("completed", "archived"), history.map { it.newStatusCode }.takeLast(2))
        assertTrue(history.takeLast(2).all { it.changedByEmployeeId == judgeId }, "история подписана судьёй")

        // Аудит: вставки приговора и архивной записи записаны от имени судьи (FR-22)
        val audit = jdbc.queryForList(
            """select entity_name, action_code, employee_id from audit_log
                where (entity_name = 'verdicts' and entity_id = ?)
                   or (entity_name = 'archive_records' and entity_id = ?)""",
            verdict.id, record.id,
        )
        assertEquals(setOf("verdicts", "archive_records"), audit.map { it["entity_name"] }.toSet())
        assertTrue(audit.all { it["action_code"] == "INSERT" && it["employee_id"] == judgeId }, "аудит подписан судьёй: $audit")

        // Второй итоговый приговор по делу невозможен
        assertThrows(ApiException::class.java) { verdicts.register(case.id, RegisterVerdictRequest(LocalDate.now(), "acquittal", "Снова"), null) }
        assertEquals(1L, jdbc.queryForObject("select count(*) from verdicts where case_id = ?", Long::class.java, case.id))
    }

    @Test
    fun secondFinalVerdictIsRejectedByUniqueIndex() {
        val case = caseInHearing()
        verdicts.register(case.id, RegisterVerdictRequest(LocalDate.now(), "acquittal", "Оправдан"), null)

        // Обход приложения: прямая вставка второго итогового приговора
        val error = assertThrows(DataAccessException::class.java) {
            jdbc.update(
                "insert into verdicts (case_id, judge_id, verdict_date, outcome, summary) values (?, ?, ?, ?, ?)",
                case.id, judgeId, LocalDate.now(), "acquittal", "Второй приговор",
            )
        }
        assertTrue(messageOf(error).contains("ux_one_final_verdict"), "нарушен именно частичный уникальный индекс: ${messageOf(error)}")
        assertEquals(1L, jdbc.queryForObject("select count(*) from verdicts where case_id = ?", Long::class.java, case.id))
    }

    @WithEmployee(TestFixtures.CLERK)
    @Test
    fun onlyJudgeRegistersVerdict() {
        val case = caseInHearing()
        assertThrows(AccessDeniedException::class.java) { verdicts.register(case.id, RegisterVerdictRequest(LocalDate.now(), "acquittal", "x"), null) }
        assertEquals("hearing", cases.getCard(case.id).case.statusCode)
        assertNull(verdicts.getByCase(case.id))
    }

    @Test
    fun verdictValidationRejectsMissingPenaltyAndFutureDate() {
        val case = caseInHearing()
        assertThrows(ValidationException::class.java) { verdicts.register(case.id, RegisterVerdictRequest(LocalDate.now(), "conviction", "Виновен"), null) }
        assertThrows(ValidationException::class.java) { verdicts.register(case.id, RegisterVerdictRequest(LocalDate.now().plusDays(1), "acquittal", "x"), null) }
        assertThrows(ValidationException::class.java) { verdicts.register(case.id, RegisterVerdictRequest(LocalDate.now(), "pardon", "x"), null) }
        assertNull(verdicts.getByCase(case.id))
        assertNull(archive.getByCase(case.id), "после отказов дело не завершено и не архивировано")
        assertEquals("hearing", cases.getCard(case.id).case.statusCode)
    }

    @Test
    fun verdictIsRejectedOutsideHearingStage() {
        val case = caseTransferredToCourt()

        // Сервис объясняет отказ понятным текстом
        val byService = assertThrows(BusinessRuleException::class.java) { verdicts.register(case.id, RegisterVerdictRequest(LocalDate.now(), "acquittal", "x"), null) }
        assertTrue(byService.message.contains("судебном рассмотрении"), byService.message)

        // Обход приложения: функцию этапа 2 напрямую. Дело не в судебном рассмотрении —
        // триггер статусов отклоняет переход в completed, и приговор не сохраняется
        val byFunction = assertThrows(DataAccessException::class.java) {
            jdbc.queryForObject(
                "select fn_record_verdict(?, ?, current_date, 'acquittal', 'Обход приложения')",
                Long::class.java, case.id, judgeId,
            )
        }
        assertTrue(messageOf(byFunction).contains("transferred_to_court -> completed"), messageOf(byFunction))
        assertNull(verdicts.getByCase(case.id))
        assertEquals("transferred_to_court", cases.getCard(case.id).case.statusCode)
    }

    @Test
    fun verdictFunctionRejectsNonJudgeAndRepeatedVerdict() {
        val case = caseInHearing()

        // Функция этапа 2 сама проверяет роль: приговор от имени следователя
        val notJudge = assertThrows(DataAccessException::class.java) {
            jdbc.queryForObject(
                "select fn_record_verdict(?, ?, current_date, 'acquittal', 'От чужого имени')",
                Long::class.java, case.id, fixtures.employeeId(TestFixtures.INVESTIGATOR),
            )
        }
        assertTrue(messageOf(notJudge).contains("только судья"), messageOf(notJudge))
        assertNull(verdicts.getByCase(case.id))

        verdicts.register(case.id, RegisterVerdictRequest(LocalDate.now(), "acquittal", "Оправдан"), null)

        // Повторный вызов функции для того же дела отклоняется её собственной проверкой
        val repeated = assertThrows(DataAccessException::class.java) {
            jdbc.queryForObject(
                "select fn_record_verdict(?, ?, current_date, 'acquittal', 'Снова')",
                Long::class.java, case.id, judgeId,
            )
        }
        assertTrue(messageOf(repeated).contains("уже зарегистрирован итоговый приговор"), messageOf(repeated))
    }

    @Test
    fun verdictTriggerRequiresJudgeRoleAndArchiveTriggerRequiresSameCase() {
        val case = caseInHearing()
        // Приговор от имени следователя — без роли JUDGE
        val notJudge = assertThrows(DataAccessException::class.java) {
            jdbc.update(
                "insert into verdicts (case_id, judge_id, verdict_date, outcome, summary) values (?, ?, ?, ?, ?)",
                case.id, fixtures.employeeId(TestFixtures.INVESTIGATOR), LocalDate.now(), "acquittal", "От чужого имени",
            )
        }
        assertTrue(messageOf(notJudge).contains("ролью JUDGE"))

        verdicts.register(case.id, RegisterVerdictRequest(LocalDate.now(), "acquittal", "Оправдан"), null)

        // Архивная запись со ссылкой на приговор другого дела
        val other = caseTransferredToCourt()
        val error = assertThrows(DataAccessException::class.java) {
            jdbc.update(
                """insert into archive_records (case_id, verdict_id, archive_number, archived_by)
                   values (?, (select verdict_id from verdicts where case_id = ?), 'ARC-TEST-000001', ?)""",
                other.id, case.id, judgeId,
            )
        }
        assertTrue(messageOf(error).contains("итоговый приговор этого же уголовного дела"), messageOf(error))
        assertNull(archive.getByCase(other.id))
    }

    @Test
    fun caseWithoutVerdictIsNotArchived() {
        val case = caseInHearing()
        assertNull(archive.getByCase(case.id))
        assertEquals("hearing", cases.getCard(case.id).case.statusCode)
    }

    @Test
    fun verdictWithDocumentKeepsFileNextToVerdict() {
        val case = caseInHearing()
        val document = MockMultipartFile("verdict.pdf", "verdict.pdf", "application/pdf", "приговор".toByteArray())
        val verdict = verdicts.register(case.id, RegisterVerdictRequest(LocalDate.now(), "acquittal", "Оправдан"), document)
        assertTrue(verdict.documentAttached)
        assertEquals("archived", cases.getCard(case.id).case.statusCode)
    }

    @Test
    fun presumptionOfInnocenceVerdictDoesNotChangeProceduralStatus() {
        val case = caseTransferredToCourt()
        val personId = asEmployee(TestFixtures.INVESTIGATOR) {
            val person = persons.create(CreatePersonRequest("Подозреваев", "Олег", null, null, null, null))
            persons.linkToCase(case.id, LinkPersonRequest(person.id, "suspect"))
            person.id
        }
        val before = persons.personCaseStatus(personId, PageRequest()).content.first { it.caseId == case.id }
        assertEquals("suspect", before.proceduralRoleCode)
        assertNull(before.courtOutcome, "до приговора итог суда не определён (FR-23)")

        asEmployee(TestFixtures.CLERK) { cases.changeStatus(case.id, ChangeCaseStatusRequest("hearing")) }
        verdicts.register(case.id, RegisterVerdictRequest(LocalDate.now(), "acquittal", "Оправдан"), null)

        val after = persons.personCaseStatus(personId, PageRequest()).content.first { it.caseId == case.id }
        assertEquals("suspect", after.proceduralRoleCode, "процессуальный статус лица приговор не меняет")
        assertEquals("acquittal", after.courtOutcome, "итог суда хранится отдельным полем")
        assertNotNull(after.verdictDate)
    }
}
