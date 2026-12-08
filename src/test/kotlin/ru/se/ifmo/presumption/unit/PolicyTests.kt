package ru.se.ifmo.presumption.unit

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import ru.se.ifmo.presumption.domain.enums.CaseStatusCode
import ru.se.ifmo.presumption.domain.enums.HearingStatus
import ru.se.ifmo.presumption.exception.BusinessRuleException
import ru.se.ifmo.presumption.service.policy.CaseStatusPolicy
import ru.se.ifmo.presumption.service.policy.HearingStatusPolicy

/** Правила смены статуса дела (FR-04) — без базы. */
class CaseStatusPolicyTest {

    @Test
    fun caseMovesThroughStagesOnlyInOrder() {
        // Стадии идут строго по очереди, как в отчёте этапа 1
        CaseStatusCode.entries.zipWithNext().forEach { (from, to) -> assertTrue(CaseStatusPolicy.canMove(from, to), "$from -> $to") }

        // Перепрыгнуть стадию или вернуться назад нельзя
        assertFalse(CaseStatusPolicy.canMove(CaseStatusCode.REGISTERED, CaseStatusCode.HEARING))
        assertFalse(CaseStatusPolicy.canMove(CaseStatusCode.INVESTIGATION, CaseStatusCode.COMPLETED))
        assertFalse(CaseStatusPolicy.canMove(CaseStatusCode.COMPLETED, CaseStatusCode.HEARING))
        assertFalse(CaseStatusPolicy.canMove(CaseStatusCode.ARCHIVED, CaseStatusCode.REGISTERED))
    }

    @Test
    fun archivedCaseHasNoNextStage() {
        assertNull(CaseStatusPolicy.next(CaseStatusCode.ARCHIVED))
    }

    @Test
    fun eachStageHasItsOwnSingleNextStage() {
        val nextStages = CaseStatusCode.entries.mapNotNull { CaseStatusPolicy.next(it) }
        assertEquals(nextStages.distinct(), nextStages, "две стадии не ведут в одну и ту же следующую")
        assertEquals(CaseStatusCode.entries.drop(1), nextStages)
    }

    @Test
    fun errorExplainsWhatIsAllowed() {
        val error = assertThrows(BusinessRuleException::class.java) {
            CaseStatusPolicy.requireMove(CaseStatusCode.REGISTERED, CaseStatusCode.ARCHIVED)
        }
        assertTrue(error.message.contains("registered -> archived"))
        assertTrue(error.message.contains("investigation"), "подсказка, какой статус допустим следующим")

        val closed = assertThrows(BusinessRuleException::class.java) {
            CaseStatusPolicy.requireMove(CaseStatusCode.ARCHIVED, CaseStatusCode.COMPLETED)
        }
        assertTrue(closed.message.contains("уже в архиве"))
    }
}

/** Правила смены состояния заседания (FR-16) — без базы. */
class HearingStatusPolicyTest {

    @Test
    fun scheduledHearingCanBeConfirmedPostponedCancelledOrCompleted() {
        HearingStatus.SCHEDULED.next().forEach { HearingStatusPolicy.requireMove(HearingStatus.SCHEDULED, it) }
        assertEquals(setOf(HearingStatus.CONFIRMED, HearingStatus.POSTPONED, HearingStatus.CANCELLED, HearingStatus.COMPLETED), HearingStatus.SCHEDULED.next())
    }

    @Test
    fun confirmedHearingCannotBecomeScheduledAgain() {
        assertFalse(HearingStatus.CONFIRMED.next().contains(HearingStatus.SCHEDULED))
        assertThrows(BusinessRuleException::class.java) { HearingStatusPolicy.requireMove(HearingStatus.CONFIRMED, HearingStatus.SCHEDULED) }
    }

    @Test
    fun postponedHearingCanBePostponedAgain() {
        HearingStatusPolicy.requireMove(HearingStatus.POSTPONED, HearingStatus.POSTPONED)
        HearingStatusPolicy.requireMove(HearingStatus.POSTPONED, HearingStatus.CONFIRMED)
    }

    @Test
    fun closedHearingCannotChange() {
        listOf(HearingStatus.COMPLETED, HearingStatus.CANCELLED).forEach { closed ->
            assertTrue(closed.isTerminal)
            HearingStatus.entries.filter { it != closed }.forEach { target ->
                assertThrows(BusinessRuleException::class.java) { HearingStatusPolicy.requireMove(closed, target) }
            }
        }
        val error = assertThrows(BusinessRuleException::class.java) { HearingStatusPolicy.requireMove(HearingStatus.CANCELLED, HearingStatus.CONFIRMED) }
        assertTrue(error.message.contains("уже закрыто"))
    }

    @Test
    fun errorMessageListsAllowedStatuses() {
        val error = assertThrows(BusinessRuleException::class.java) { HearingStatusPolicy.requireMove(HearingStatus.CONFIRMED, HearingStatus.SCHEDULED) }
        assertTrue(error.message.contains("postponed, cancelled, completed"))
    }
}
