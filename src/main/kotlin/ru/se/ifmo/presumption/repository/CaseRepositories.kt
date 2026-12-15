package ru.se.ifmo.presumption.repository

import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.CrudRepository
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

    /** Идентификаторы дел, которые ведёт следователь, — так ограничивают доступ в списках. */
    @Query("select c.caseId from CriminalCase c where c.investigatorId = :investigatorId")
    fun findCaseIdsByInvestigatorId(@Param("investigatorId") investigatorId: Long): List<Long>

    /**
     * Поиск дел с фильтрами. Любой фильтр может быть пустым — тогда он не применяется.
     * [statusCodes] — дело в одном из этих статусов; [ids] — только заданные дела, так журнал
     * узнаёт номера дел по идентификаторам из записей страницы (доступ сотрудника учитывается тоже здесь).
     * [query] ищется в номере дела и кратком описании; символы `%` и `_` в нём экранированы.
     */
    @Query(
        """
        select c from CriminalCase c
        join CaseStatus s on s.statusId = c.statusId
        where (:statusCodes is null or s.code in :statusCodes)
          and (:investigatorId is null or c.investigatorId = :investigatorId)
          and (:categoryId is null or c.categoryId = :categoryId)
          and (:ids is null or c.caseId in :ids)
          and (:query is null
               or lower(c.caseNumber) like :query escape '\'
               or lower(coalesce(c.shortDescription, '')) like :query escape '\')
        order by c.registrationDate desc, c.caseId desc
        """,
    )
    fun search(
        @Param("statusCodes") statusCodes: List<String>?,
        @Param("investigatorId") investigatorId: Long?,
        @Param("categoryId") categoryId: Long?,
        @Param("ids") ids: List<Long>?,
        @Param("query") query: String?,
        pageable: Pageable,
    ): Page<CriminalCase>
}

/** Физические лица. */
interface PersonRepository : JpaRepository<Person, Long> {

    /**
     * Поиск по фамилии и имени; [pattern] — уже обрамлён символами `%` и в нижнем регистре.
     * [ids] — только заданные лица: так журнал узнаёт фамилии по идентификаторам из записей страницы.
     */
    @Query(
        """
        select p from Person p
        where (:ids is null or p.personId in :ids)
          and (:pattern is null or lower(p.lastName) like :pattern escape '\' or lower(p.firstName) like :pattern escape '\')
        order by p.lastName, p.firstName, p.personId
        """,
    )
    fun search(@Param("pattern") pattern: String?, @Param("ids") ids: List<Long>?, pageable: Pageable): Page<Person>

    /**
     * Представление `v_person_case_status`: страница дел лица с его ролью в каждом.
     * Роль и итог суда возвращаются раздельно, признака «виновен» нет (FR-23).
     * Право доступа применяется до разбиения на страницы: [seesAll] — ограничений нет,
     * иначе остаются дела из [readableIds]. Отдельное дело может занимать несколько строк —
     * по роли в каждой, поэтому сортировка заканчивается кодом роли.
     */
    @Query(
        nativeQuery = true,
        countQuery = """
            SELECT count(*)
              FROM v_person_case_status s
             WHERE s.person_id = :personId AND (:seesAll = TRUE OR s.case_id IN (:readableIds))
            """,
        value = """
            SELECT * FROM v_person_case_status s
             WHERE s.person_id = :personId AND (:seesAll = TRUE OR s.case_id IN (:readableIds))
             ORDER BY s.case_number, s.procedural_role_code
            """,
    )
    fun personCaseStatus(
        @Param("personId") personId: Long,
        @Param("seesAll") seesAll: Boolean,
        @Param("readableIds") readableIds: Collection<Long>,
        pageable: Pageable,
    ): Page<PersonCaseStatusRow>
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

    /** В скольких связях участвует лицо. */
    fun countByIdPersonId(personId: Long): Long

    /** Число участников дела — ярлык вкладки в карточке дела. */
    fun countByIdCaseId(caseId: Long): Long

    /**
     * Страница участников дела по ФИО — вкладка карточки дела.
     * Последние ключи сортировки — идентификаторы лица и роли: у тёзок и у лица с несколькими
     * ролями страницы иначе повторяли бы строки.
     */
    @Query(
        """
        select cp from CasePerson cp join Person p on p.personId = cp.id.personId
        where cp.id.caseId = :caseId
        order by p.lastName, p.firstName, p.middleName, cp.id.personId, cp.id.proceduralRoleId
        """,
    )
    fun findPageByCaseId(@Param("caseId") caseId: Long, pageable: Pageable): Page<CasePerson>
}

/** Контрольные сроки дел. */
interface CaseDeadlineRepository : JpaRepository<CaseDeadline, Long> {

    /** Сроки дела по возрастанию даты; у строк с одной датой порядок задаёт идентификатор. */
    fun findByCaseIdOrderByDueAtAscDeadlineIdAsc(caseId: Long, pageable: Pageable): Page<CaseDeadline>

    /** Число сроков дела — ярлык вкладки в карточке дела. */
    fun countByCaseId(caseId: Long): Long
}

/**
 * История статусов дела. Пишется только триггером, поэтому репозиторий только читает:
 * методов `save` и `delete` у него нет.
 */
interface CaseStatusHistoryRepository : CrudRepository<CaseStatusHistory, Long> {

    /** История дела в хронологическом порядке. */
    fun findByCaseIdOrderByHistoryIdAsc(caseId: Long): List<CaseStatusHistory>
}
