package ru.se.ifmo.presumption.repository

import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.CrudRepository
import org.springframework.data.repository.Repository
import org.springframework.data.repository.query.Param
import ru.se.ifmo.presumption.domain.entity.CaseCategory
import ru.se.ifmo.presumption.domain.entity.CaseDeadline
import ru.se.ifmo.presumption.domain.entity.CasePerson
import ru.se.ifmo.presumption.domain.entity.CasePersonId
import ru.se.ifmo.presumption.domain.entity.CaseStatus
import ru.se.ifmo.presumption.domain.entity.CaseStatusHistory
import ru.se.ifmo.presumption.domain.entity.CriminalCase
import ru.se.ifmo.presumption.domain.entity.EvidenceType
import ru.se.ifmo.presumption.domain.entity.Person
import ru.se.ifmo.presumption.domain.entity.ProceduralRole
import java.time.LocalDate

/** Справочник категорий дел. */
interface CaseCategoryRepository : JpaRepository<CaseCategory, Long> {

    /** Категория по коду, например `THEFT`. */
    fun findByCode(code: String): CaseCategory?
}

/** Справочник статусов дела. */
interface CaseStatusRepository : JpaRepository<CaseStatus, Long> {

    /** Статус по коду, например `hearing`. */
    fun findByCode(code: String): CaseStatus?
}

/** Справочник процессуальных ролей. */
interface ProceduralRoleRepository : JpaRepository<ProceduralRole, Long> {

    /** Роль по коду, например `suspect`. */
    fun findByCode(code: String): ProceduralRole?
}

/** Справочник типов доказательств. */
interface EvidenceTypeRepository : JpaRepository<EvidenceType, Long> {

    /** Тип по коду, например `digital`. */
    fun findByCode(code: String): EvidenceType?
}

/** Реестр уголовных дел. */
interface CriminalCaseRepository : JpaRepository<CriminalCase, Long> {

    /** Дело по уникальному номеру. */
    fun findByCaseNumber(caseNumber: String): CriminalCase?

    /**
     * Поиск дел с фильтрами. Любой фильтр может быть пустым — тогда он не применяется.
     * [query] ищется в номере дела и кратком описании; символы `%` и `_` в нём экранированы.
     */
    @Query(
        """
        select c from CriminalCase c
        join CaseStatus s on s.statusId = c.statusId
        where (:statusCode is null or s.code = :statusCode)
          and (:investigatorId is null or c.investigatorId = :investigatorId)
          and (:categoryId is null or c.categoryId = :categoryId)
          and (:query is null
               or lower(c.caseNumber) like :query escape '\'
               or lower(coalesce(c.shortDescription, '')) like :query escape '\')
        order by c.registrationDate desc, c.caseId desc
        """,
    )
    fun search(
        @Param("statusCode") statusCode: String?,
        @Param("investigatorId") investigatorId: Long?,
        @Param("categoryId") categoryId: Long?,
        @Param("query") query: String?,
        pageable: Pageable,
    ): Page<CriminalCase>
}

/** Физические лица. */
interface PersonRepository : JpaRepository<Person, Long> {

    /** Поиск по фамилии и имени; [pattern] — уже обрамлён символами `%`. */
    @Query(
        """
        select p from Person p
        where lower(p.lastName) like lower(:pattern) or lower(p.firstName) like lower(:pattern)
        order by p.lastName, p.firstName, p.personId
        """,
    )
    fun search(@Param("pattern") pattern: String, pageable: Pageable): Page<Person>

    /**
     * Представление `v_person_case_status`: в каких делах участвует лицо и с какой ролью.
     * Роль и итог суда возвращаются раздельно, признака «виновен» нет (FR-23).
     */
    @Query(nativeQuery = true, value = "select * from v_person_case_status where person_id = :personId order by case_number")
    fun personCaseStatus(@Param("personId") personId: Long): List<PersonCaseStatusRow>
}

/** Строка представления `v_person_case_status`. */
interface PersonCaseStatusRow {
    val personId: Long
    val lastName: String
    val firstName: String
    val middleName: String?
    val caseId: Long
    val caseNumber: String
    val proceduralRoleCode: String
    val proceduralRole: String
    val courtOutcome: String?
    val verdictDate: LocalDate?
}

/** Участники дел. */
interface CasePersonRepository : JpaRepository<CasePerson, CasePersonId> {

    /** Все связи дела: кто и в какой роли участвует. */
    fun findByIdCaseId(caseId: Long): List<CasePerson>

    /** Все роли лица в конкретном деле. */
    fun findByIdCaseIdAndIdPersonId(caseId: Long, personId: Long): List<CasePerson>

    /** Все дела, в которых участвует лицо. */
    fun findByIdPersonId(personId: Long): List<CasePerson>

    /** В скольких связях участвует лицо. */
    fun countByIdPersonId(personId: Long): Long
}

/** Контрольные сроки дел. */
interface CaseDeadlineRepository : JpaRepository<CaseDeadline, Long> {

    /** Сроки дела по возрастанию даты. */
    fun findByCaseIdOrderByDueAtAsc(caseId: Long): List<CaseDeadline>
}

/**
 * История статусов дела. Пишется только триггером, поэтому репозиторий только читает:
 * методов `save` и `delete` у него нет.
 */
interface CaseStatusHistoryRepository : CrudRepository<CaseStatusHistory, Long> {

    /** История дела в хронологическом порядке. */
    fun findByCaseIdOrderByHistoryIdAsc(caseId: Long): List<CaseStatusHistory>
}
