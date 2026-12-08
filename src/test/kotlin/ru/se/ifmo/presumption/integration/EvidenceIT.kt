package ru.se.ifmo.presumption.integration

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.dao.DataAccessException
import org.springframework.mock.web.MockMultipartFile
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.core.context.SecurityContextHolder
import ru.se.ifmo.presumption.dto.ChangeAdmissibilityRequest
import ru.se.ifmo.presumption.dto.CreateEvidenceRequest
import ru.se.ifmo.presumption.dto.TransferEvidenceRequest
import ru.se.ifmo.presumption.exception.ConflictException
import ru.se.ifmo.presumption.exception.ValidationException
import ru.se.ifmo.presumption.service.EvidenceService
import ru.se.ifmo.presumption.support.TestFixtures
import ru.se.ifmo.presumption.support.WithEmployee
import java.time.LocalDate
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Доказательства (UC-3): регистрация, файлы, цепочка владения, допуск и утеря.
 * Передачу выполняет функция этапа 2 `fn_transfer_evidence`, проверки — триггеры этапа 2.
 */
class EvidenceIT : ScenarioTest() {

    @Autowired
    lateinit var evidence: EvidenceService

    /** Регистрирует доказательство на новом деле от имени сотрудника хранения. */
    private fun newEvidence(storageExpiresAt: LocalDate? = null): Long {
        val caseId = asEmployee(TestFixtures.INVESTIGATOR) { cases.create(newCaseRequest()).id }
        return asEmployee(TestFixtures.EVIDENCE_OFFICER) {
            evidence.create(CreateEvidenceRequest(caseId, "digital", "Мобильный телефон", null, "Камера хранения № 2", storageExpiresAt)).id
        }
    }

    @Test
    fun holderTransfersEvidenceAndChainOfCustodyIsKept() {
        val evidenceId = newEvidence()
        val holder = fixtures.employeeId(TestFixtures.EVIDENCE_OFFICER)
        val recipient = fixtures.employeeId(TestFixtures.INVESTIGATOR)

        val result = asEmployee(TestFixtures.EVIDENCE_OFFICER) {
            evidence.transfer(evidenceId, TransferEvidenceRequest(recipient, "Следственный кабинет № 3", "На исследование"))
        }
        assertEquals(recipient, result.currentCustodianId)
        assertEquals("Следственный кабинет № 3", result.currentLocation)
        assertEquals(1, result.transfers.size)
        assertEquals(holder, result.transfers.first().fromEmployeeId)
        assertEquals("Камера хранения № 2", result.transfers.first().fromLocation)

        val actor = jdbc.queryForObject(
            "select employee_id from audit_log where entity_name = 'evidences' and entity_id = ? and action_code = 'UPDATE'",
            Long::class.java,
            evidenceId,
        )
        assertEquals(holder, actor, "смена держателя записана в аудит с сотрудником")
    }

    @WithEmployee(TestFixtures.INVESTIGATOR)
    @Test
    fun nonHolderCannotTransferEvidence() {
        val case = cases.create(newCaseRequest())
        val evidenceId = asEmployee(TestFixtures.EVIDENCE_OFFICER) {
            evidence.create(CreateEvidenceRequest(case.id, "document", "Протокол", null, "Камера 1", null)).id
        }
        // Следователь имеет доступ к делу, но не является держателем
        assertThrows(ConflictException::class.java) { evidence.transfer(evidenceId, TransferEvidenceRequest(fixtures.employeeId(TestFixtures.INVESTIGATOR_2), "Кабинет", null)) }
    }

    @Test
    fun transferByNonHolderIsRejectedByTriggerOfStageTwo() {
        val evidenceId = newEvidence()
        // Обход приложения: прямая вставка в цепочку владения от чужого имени
        val error = assertThrows(DataAccessException::class.java) {
            jdbc.update(
                "insert into evidence_transfers (evidence_id, from_employee_id, to_employee_id, from_location, to_location) values (?, ?, ?, ?, ?)",
                evidenceId, fixtures.employeeId(TestFixtures.INVESTIGATOR), fixtures.employeeId(TestFixtures.INVESTIGATOR_2), "A", "B",
            )
        }
        assertTrue(generateSequence<Throwable>(error) { it.cause }.any { it.message?.contains("только текущий ответственный сотрудник") == true })
        assertEquals(0L, jdbc.queryForObject("select count(*) from evidence_transfers where evidence_id = ?", Long::class.java, evidenceId))
    }

    @Test
    fun transferHistoryIsImmutable() {
        val evidenceId = newEvidence()
        asEmployee(TestFixtures.EVIDENCE_OFFICER) {
            evidence.transfer(evidenceId, TransferEvidenceRequest(fixtures.employeeId(TestFixtures.INVESTIGATOR), "Кабинет 3", null))
        }
        val transferId = jdbc.queryForObject("select transfer_id from evidence_transfers where evidence_id = ?", Long::class.java, evidenceId)
        val update = assertThrows(DataAccessException::class.java) { jdbc.update("update evidence_transfers set note = 'правка' where transfer_id = ?", transferId) }
        assertTrue(generateSequence<Throwable>(update) { it.cause }.any { it.message?.contains("История передачи доказательств неизменяема") == true })
        assertThrows(DataAccessException::class.java) { jdbc.update("delete from evidence_transfers where transfer_id = ?", transferId) }
    }

    @Test
    fun twoParallelTransfersFromTheSameStateGiveOneSuccessAndOneConflict() {
        val evidenceId = newEvidence()
        val toA = fixtures.employeeId(TestFixtures.INVESTIGATOR)
        val toB = fixtures.employeeId(TestFixtures.INVESTIGATOR_2)
        val ready = CountDownLatch(2)
        val start = CountDownLatch(1)

        fun attempt(to: Long): Callable<Boolean> = Callable {
            SecurityContextHolder.setContext(security.contextFor(TestFixtures.EVIDENCE_OFFICER))
            ready.countDown()
            start.await(5, TimeUnit.SECONDS)
            try {
                evidence.transfer(evidenceId, TransferEvidenceRequest(to, "Место $to", null))
                true
            } catch (e: ConflictException) {
                false
            }
        }

        val pool = Executors.newFixedThreadPool(2)
        try {
            val first = pool.submit(attempt(toA))
            val second = pool.submit(attempt(toB))
            assertTrue(ready.await(5, TimeUnit.SECONDS), "оба потока стартовали")
            start.countDown()
            val outcomes = listOf(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS))
            assertEquals(1, outcomes.count { it }, "ровно одна передача прошла (NFR-06)")
            assertEquals(1, outcomes.count { !it }, "вторая получила сообщение о конфликте")
        } finally {
            pool.shutdownNow()
        }
        assertEquals(1L, jdbc.queryForObject("select count(*) from evidence_transfers where evidence_id = ?", Long::class.java, evidenceId))
    }

    @WithEmployee(TestFixtures.EVIDENCE_OFFICER)
    @Test
    fun admissibilityChangeRequiresReasonAndKeepsHistoryInAudit() {
        val caseId = asEmployee(TestFixtures.INVESTIGATOR) { cases.create(newCaseRequest()).id }
        val evidenceId = asEmployee(TestFixtures.INVESTIGATOR) {
            evidence.create(CreateEvidenceRequest(caseId, "document", "Протокол", null, "Камера 1", null)).id
        }

        assertThrows(ValidationException::class.java) { evidence.changeAdmissibility(evidenceId, ChangeAdmissibilityRequest("admitted", "")) }
        val changed = evidence.changeAdmissibility(evidenceId, ChangeAdmissibilityRequest("admitted", "Получены оригиналы"))
        assertEquals("admitted", changed.admissibilityStatus)
        assertEquals("Получены оригиналы", changed.admissibilityReason)

        // FR-09: прежний статус и основание — в аудите
        val rows = jdbc.queryForList(
            "select action_code, old_data::text, new_data::text from audit_log where entity_name = 'evidences' and entity_id = ? order by audit_id",
            evidenceId,
        )
        assertEquals(listOf("INSERT", "UPDATE"), rows.map { it["action_code"] })
        val update = rows.first { it["action_code"] == "UPDATE" }
        assertTrue(update["old_data"].toString().contains("\"admissibility_status\": \"under_review\""), update["old_data"].toString())
        assertTrue(update["new_data"].toString().contains("\"admissibility_status\": \"admitted\""), update["new_data"].toString())
        assertTrue(update["new_data"].toString().contains("Получены оригиналы"), "основание изменения сохранено")
    }

    @WithEmployee(TestFixtures.EVIDENCE_OFFICER)
    @Test
    fun lostEvidenceCannotBeTransferredAndHolderGetsNotified() {
        val caseId = asEmployee(TestFixtures.INVESTIGATOR) { cases.create(newCaseRequest()).id }
        val evidenceId = evidence.create(CreateEvidenceRequest(caseId, "physical", "Нож", null, "Камера 2", null)).id
        evidence.registerLoss(evidenceId, ru.se.ifmo.presumption.dto.RegisterLossRequest("Следователь сообщил о пропаже"))

        val after = evidence.get(evidenceId)
        assertTrue(after.lost)
        assertThrows(ru.se.ifmo.presumption.exception.BusinessRuleException::class.java) {
            evidence.transfer(evidenceId, TransferEvidenceRequest(fixtures.employeeId(TestFixtures.INVESTIGATOR), "Кабинет", null))
        }

        val alert = jdbc.queryForObject(
            "select count(*) from notifications where evidence_id = ? and recipient_employee_id = ? and subject like 'Зарегистрирована утеря%'",
            Long::class.java,
            evidenceId,
            fixtures.employeeId(TestFixtures.EVIDENCE_OFFICER),
        )
        assertEquals(1L, alert, "держатель получил уведомление об утере (FR-11)")
    }

    @Test
    fun storageExpiryReminderIsCreatedOnce() {
        val evidenceId = newEvidence(storageExpiresAt = LocalDate.now().plusDays(2))
        val first = asEmployee(TestFixtures.EVIDENCE_OFFICER) { evidence.createStorageExpiryNotifications(LocalDate.now()) }
        val second = asEmployee(TestFixtures.EVIDENCE_OFFICER) { evidence.createStorageExpiryNotifications(LocalDate.now()) }
        assertTrue(first >= 1)
        assertEquals(0, second, "повторный запуск ничего не дублирует (FR-11)")
        assertEquals(1L, jdbc.queryForObject("select count(*) from notifications where evidence_id = ?", Long::class.java, evidenceId))
    }

    @WithEmployee(TestFixtures.EVIDENCE_OFFICER)
    @Test
    fun fileIsAttachedStoredAndReadBack() {
        val caseId = asEmployee(TestFixtures.INVESTIGATOR) { cases.create(newCaseRequest()).id }
        val evidenceId = evidence.create(CreateEvidenceRequest(caseId, "photo", "Фотография", null, "Камера 1", null)).id
        val bytes = "содержимое файла доказательства".toByteArray()

        val withFile = evidence.attachFile(evidenceId, MockMultipartFile("file", "photo.jpg", "image/jpeg", bytes))
        assertEquals(1, withFile.files.size)
        assertEquals("photo.jpg", withFile.files.first().originalName)

        val loaded = evidence.loadFile(withFile.files.first().id)
        assertArrayEquals(bytes, loaded.resource.inputStream.readBytes())
    }

    @WithEmployee(TestFixtures.PROSECUTOR)
    @Test
    fun prosecutorCannotRegisterEvidence() {
        assertThrows(AccessDeniedException::class.java) { evidence.create(CreateEvidenceRequest(1L, "document", "x", null, "y", null)) }
    }
}
