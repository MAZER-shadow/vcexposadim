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
import ru.se.ifmo.presumption.dto.PageRequest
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

    @WithEmployee(TestFixtures.HEAD)
    @Test
    fun listIsPagedAndSearchCountsMatchingProfiles() {
        val lastName = "Пагинационов" + fixtures.caseNumber().takeLast(4)
        val created = (1..25).map { index -> fixtures.newProsecutor(if (index % 2 == 0) "THEFT" else "FRAUD", lastName = lastName) }
        val busy = created[3]
        val case = caseTransferredToCourt() // категория THEFT
        prosecutors.assign(case.id, AssignProsecutorRequest(fixtures.employeeId(busy), "Закрепление за делом"))

        // Поиск по фамилии применяется до разбиения: «всего» считают только подходящие профили, страницы заполнены
        val first = prosecutors.listProfiles(lastName, PageRequest(0, 10))
        val second = prosecutors.listProfiles(lastName, PageRequest(1, 10))
        val third = prosecutors.listProfiles(lastName, PageRequest(2, 10))
        assertEquals(25, first.totalElements, "в «всего» только найденные профили, а не все прокуроры системы")
        assertEquals(3, first.totalPages)
        assertEquals(listOf(10, 10, 5), listOf(first, second, third).map { it.content.size })
        val listed = listOf(first, second, third).flatMap { it.content }
        assertEquals(created.map { fixtures.employeeId(it) }.toSet(), listed.map { it.employeeId }.toSet(), "страницы вместе дают все найденные профили")
        assertEquals(25, listed.map { it.employeeId }.toSet().size, "профиль не попадает на две страницы")
        val names = listed.map { it.fullName }
        assertEquals(names.sorted(), names, "порядок списка — по ФИО")
        assertTrue(prosecutors.listProfiles(null, PageRequest(0, 100)).totalElements >= 25)

        // Строка списка несёт те же сведения, что и карточка профиля, включая нагрузку и специализацию
        val busyId = fixtures.employeeId(busy)
        val row = listed.first { it.employeeId == busyId }
        assertEquals(prosecutors.getProfile(busyId), row)
        assertEquals(1, row.activeAssignments)
        assertEquals(listOf("THEFT"), row.categories.map { it.code })
        assertTrue(listed.filter { it.employeeId != busyId }.all { it.activeAssignments == 0L }, "нагрузка чужими назначениями не задаётся")
        assertEquals(listOf("FRAUD"), listed.first { it.employeeId == fixtures.employeeId(created[0]) }.categories.map { it.code })

        assertTrue(prosecutors.listProfiles(lastName.lowercase(), PageRequest(0, 10)).content.all { it.fullName.startsWith(lastName) }, "поиск нечувствителен к регистру")
        assertEquals(0, prosecutors.listProfiles("Нет такой фамилии", PageRequest(0, 10)).totalElements)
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
