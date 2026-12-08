package ru.se.ifmo.presumption.integration

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.security.access.AccessDeniedException
import ru.se.ifmo.presumption.dto.AssignProsecutorRequest
import ru.se.ifmo.presumption.dto.CaseFilter
import ru.se.ifmo.presumption.dto.UpdateProsecutorProfileRequest
import ru.se.ifmo.presumption.exception.BusinessRuleException
import ru.se.ifmo.presumption.exception.ValidationException
import ru.se.ifmo.presumption.service.ProsecutorService
import ru.se.ifmo.presumption.support.TestFixtures
import ru.se.ifmo.presumption.support.WithEmployee

/**
 * Назначение прокуроров (UC-4): рекомендации и назначения выполняют функции этапа 2
 * `fn_recommend_prosecutor` и `fn_assign_prosecutor`. Каждый тест берёт новых прокуроров,
 * чтобы не зависеть от чужих сценариев.
 */
class ProsecutorAssignmentIT : ScenarioTest() {

    @Autowired
    lateinit var prosecutors: ProsecutorService

    @WithEmployee(TestFixtures.HEAD)
    @Test
    fun recommendationPutsMatchingSpecializationFirst() {
        val theft = fixtures.newProsecutor("THEFT")
        val fraud = fixtures.newProsecutor("FRAUD")
        val case = caseTransferredToCourt() // категория THEFT

        val recommendation = prosecutors.recommend(case.id)
        assertNotNull(recommendation.recommended)
        assertTrue(recommendation.recommended!!.specializationMatch, "первым — прокурор нужной специализации")
        assertTrue(recommendation.candidates.first { it.prosecutorId == fixtures.employeeId(theft) }.specializationMatch)
        assertFalse(recommendation.candidates.first { it.prosecutorId == fixtures.employeeId(fraud) }.specializationMatch)
        assertTrue(recommendation.candidates.all { it.activeCases < it.maxActiveCases }, "перегруженные в список не попадают")
        // Все совпадающие по специализации идут раньше несовпадающих, дальше — по нагрузке
        val matches = recommendation.candidates.map { it.specializationMatch }
        assertEquals(matches.sortedDescending(), matches)
    }

    @WithEmployee(TestFixtures.HEAD)
    @Test
    fun headAssignsProsecutorAndReassignmentClosesPrevious() {
        fixtures.newProsecutor("THEFT")
        fixtures.newProsecutor("FRAUD")
        val case = caseTransferredToCourt()
        val recommended = prosecutors.recommend(case.id).recommended!!
        val other = prosecutors.recommend(case.id).candidates.first { it.prosecutorId != recommended.prosecutorId }.prosecutorId

        val first = prosecutors.assign(case.id, AssignProsecutorRequest(recommended.prosecutorId))
        assertNotNull(first.id)
        assertNull(first.endedAt)

        // Выбор не первого рекомендованного без причины отклоняется
        assertThrows(ValidationException::class.java) { prosecutors.assign(case.id, AssignProsecutorRequest(other)) }

        val second = prosecutors.assign(case.id, AssignProsecutorRequest(other, "Временная замена"))
        val history = prosecutors.assignmentHistory(case.id)
        assertEquals(2, history.size)
        assertNotNull(history.first { it.id == first.id }.endedAt, "прежнее назначение закрыто")
        assertNull(history.first { it.id == second.id }.endedAt)
        assertEquals(fixtures.employeeId(TestFixtures.HEAD), second.assignedByEmployeeId, "назначил сотрудник из сессии")
        assertEquals("Временная замена", second.reason)
    }

    @WithEmployee(TestFixtures.PROSECUTOR)
    @Test
    fun plainProsecutorCannotAssign() {
        val case = caseTransferredToCourt()
        assertThrows(AccessDeniedException::class.java) { prosecutors.recommend(case.id) }
        assertThrows(AccessDeniedException::class.java) { prosecutors.assign(case.id, AssignProsecutorRequest(1L)) }
    }

    @WithEmployee(TestFixtures.HEAD)
    @Test
    fun unavailableProsecutorIsRejectedByFunctionOfStageTwo() {
        val prosecutor = fixtures.newProsecutor("THEFT")
        val case = caseTransferredToCourt()
        val target = fixtures.employeeId(prosecutor)
        prosecutors.updateProfile(target, UpdateProsecutorProfileRequest(available = false, categoryCodes = listOf("THEFT")))

        val error = assertThrows(BusinessRuleException::class.java) { prosecutors.assign(case.id, AssignProsecutorRequest(target, "Причина")) }
        assertTrue(error.message.contains("недоступен"), error.message)
        assertEquals(0, prosecutors.assignmentHistory(case.id).size, "назначение не создано")
    }

    @WithEmployee(TestFixtures.HEAD)
    @Test
    fun loadLimitIsEnforcedByFunctionOfStageTwo() {
        val prosecutor = fixtures.newProsecutor("THEFT", maxActiveCases = 1)
        val caseA = caseTransferredToCourt()
        val caseB = caseTransferredToCourt()
        val target = fixtures.employeeId(prosecutor)
        prosecutors.updateProfile(target, UpdateProsecutorProfileRequest(maxActiveCases = 1, categoryCodes = listOf("THEFT")))

        // Кандидат может быть не первым в рекомендации — поэтому указываем причину
        prosecutors.assign(caseA.id, AssignProsecutorRequest(target, "Ограниченный лимит дел"))
        val error = assertThrows(BusinessRuleException::class.java) { prosecutors.assign(caseB.id, AssignProsecutorRequest(target, "Причина")) }
        assertTrue(error.message.contains("лимит"), error.message)
        assertEquals(0, prosecutors.assignmentHistory(caseB.id).size, "назначение сверх лимита не создано")
    }

    @Test
    fun prosecutorSeesOnlyAssignedCases() {
        val prosecutor = fixtures.newProsecutor("THEFT")
        val assigned = caseTransferredToCourt()
        val notAssigned = caseTransferredToCourt()
        asEmployee(TestFixtures.HEAD) { prosecutors.assign(assigned.id, AssignProsecutorRequest(fixtures.employeeId(prosecutor), "Закрепление за делом")) }

        val visible = asEmployee(prosecutor) { cases.list(CaseFilter(size = 100)).content }
        assertEquals(listOf(assigned.id), visible.map { it.id }, "прокурор видит только назначенные ему дела")
        assertTrue(notAssigned.id > 0)
    }
}
