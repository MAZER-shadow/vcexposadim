package ru.se.ifmo.presumption.integration

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import ru.se.ifmo.presumption.dto.CreateCourtroomRequest
import ru.se.ifmo.presumption.exception.ConflictException
import ru.se.ifmo.presumption.service.DictionaryService
import ru.se.ifmo.presumption.support.TestFixtures

/** Справочники: какие залы предлагаются формам, уникальность названия и как найти выключенный зал, чтобы включить его снова. */
class DictionaryIT : ScenarioTest() {

    @Autowired
    lateinit var dictionary: DictionaryService

    @Test
    fun inactiveCourtroomLeavesTheListOfRoomsUntilAskedExplicitly() {
        val courtroom = asEmployee(TestFixtures.ADMIN) { dictionary.createCourtroom(CreateCourtroomRequest("Зал № 999", null, 10)) }

        asEmployee(TestFixtures.ADMIN) { dictionary.setCourtroomActive(courtroom.id, false) }

        assertTrue(dictionary.courtrooms().none { it.id == courtroom.id }, "выключенный зал не предлагают для новых заседаний")
        assertTrue(
            dictionary.courtrooms(includeInactive = true).any { it.id == courtroom.id && !it.active },
            "выключенный зал находится по явному запросу",
        )
    }

    @Test
    fun duplicateCourtroomNameIsRefusedWithTheNameOfTheRoom() {
        // база между тестами не очищается: «Зал № 999» уже занят другим тестом этого класса
        val request = CreateCourtroomRequest("Зал № 997", null, 10)
        asEmployee(TestFixtures.ADMIN) { dictionary.createCourtroom(request) }

        // без проверки сервис отвечал бы общими словами об уникальности записи, пришедшими из базы
        val duplicate = assertThrows(ConflictException::class.java) {
            asEmployee(TestFixtures.ADMIN) { dictionary.createCourtroom(request) }
        }

        assertEquals("Зал с таким названием уже существует", duplicate.message)
    }

    @Test
    fun dictionaryItemsCarryTheIdsOfTheirRows() {
        // по идентификатору строки справочника интерфейс называет ссылку из журнала действий: status_id дела — стадией
        val all = dictionary.all()
        val dictionaries = listOf(
            Triple("roles", "role_id", all.roles),
            Triple("case_statuses", "status_id", all.caseStatuses),
            Triple("case_categories", "category_id", all.caseCategories),
            Triple("procedural_roles", "procedural_role_id", all.proceduralRoles),
            Triple("evidence_types", "evidence_type_id", all.evidenceTypes),
        )

        dictionaries.forEach { (table, key, items) ->
            assertTrue(items.isNotEmpty(), "$table: справочник не пуст")
            items.forEach { item ->
                val rowId = jdbc.queryForObject("select $key from $table where code = ?", Long::class.java, item.code)
                assertEquals(rowId, item.id, "$table.${item.code}: идентификатор элемента справочника")
            }
        }
    }
}
