package ru.se.ifmo.presumption.repository

import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.CrudRepository
import org.springframework.data.repository.query.Param
import ru.se.ifmo.presumption.domain.entity.Evidence
import ru.se.ifmo.presumption.domain.entity.EvidenceFile
import ru.se.ifmo.presumption.domain.entity.EvidenceTransfer
import ru.se.ifmo.presumption.domain.entity.ProsecutorAssignment
import ru.se.ifmo.presumption.domain.entity.ProsecutorCategory
import ru.se.ifmo.presumption.domain.entity.ProsecutorCategoryId
import ru.se.ifmo.presumption.domain.entity.ProsecutorProfile
import jakarta.persistence.LockModeType
import java.time.LocalDate

/** Строка списка прокуроров: профиль и данные сотрудника одним запросом. */
interface ProsecutorListRow {
    val employeeId: Long
    val lastName: String
    val firstName: String
    val middleName: String?
    val isActive: Boolean
    val maxActiveCases: Int
    val isAvailable: Boolean
    val specializationNote: String?
}

/** Строка специализации списка: прокурор, код и название категории дела. */
interface ProsecutorCategoryRow {
    val employeeId: Long
    val code: String
    val name: String
}

/** Строка нагрузки списка: прокурор и число его действующих назначений. */
interface ProsecutorLoadRow {
    val prosecutorId: Long
    val activeAssignments: Long
}

/**
 * Профиль прокурора, соединённый с учётной записью сотрудника.
 * Свойства с приставкой `is` проецируются по имени без неё: `isActive` — из столбца `active`.
 */
private const val PROFILE_WITH_EMPLOYEE = """
    select p.employeeId as employeeId, e.lastName as lastName, e.firstName as firstName, e.middleName as middleName,
           e.isActive as active, p.maxActiveCases as maxActiveCases, p.isAvailable as available,
           p.specializationNote as specializationNote
      from ProsecutorProfile p join Employee e on e.employeeId = p.employeeId
"""

/** Профили прокуроров. */
interface ProsecutorProfileRepository : JpaRepository<ProsecutorProfile, Long> {

    /** Профиль с данными сотрудника — для карточки профиля. */
    @Query("$PROFILE_WITH_EMPLOYEE where p.employeeId = :employeeId")
    fun findRowByEmployeeId(@Param("employeeId") employeeId: Long): ProsecutorListRow?

    /**
     * Страница списка прокуроров с поиском по ФИО. Поиск, сортировку и разбиение делает база:
     * страница выходит полной, а «всего» считает только подходящие профили.
     * [needle] — шаблон `LIKE` в нижнем регистре, `null` — без поиска.
     * Второй ключ сортировки — идентификатор: у однофамильцев страницы иначе повторяли бы строки.
     */
    @Query(
        PROFILE_WITH_EMPLOYEE + """
         where (:needle is null
                or lower(concat(e.lastName, ' ', e.firstName, ' ', coalesce(e.middleName, ''))) like :needle escape '\')
         order by e.lastName, e.firstName, p.employeeId
        """,
    )
    fun searchRows(@Param("needle") needle: String?, pageable: Pageable): Page<ProsecutorListRow>
}

/** Специализации прокуроров. */
interface ProsecutorCategoryRepository : JpaRepository<ProsecutorCategory, ProsecutorCategoryId> {

    /** Удалить все категории прокурора — перед сохранением нового набора. */
    fun deleteByIdEmployeeId(employeeId: Long)

    /** Категории нескольких прокуроров одним запросом — для списка. */
    @Query(
        """
        select pc.id.employeeId as employeeId, c.code as code, c.name as name
          from ProsecutorCategory pc join CaseCategory c on c.categoryId = pc.id.categoryId
         where pc.id.employeeId in :employeeIds
         order by c.code
        """,
    )
    fun findCategoriesByEmployeeIds(@Param("employeeIds") employeeIds: Collection<Long>): List<ProsecutorCategoryRow>
}

/**
 * Назначения прокуроров. Записывается только функцией этапа 2 `fn_assign_prosecutor`,
 * поэтому репозиторий только читает.
 */
interface ProsecutorAssignmentRepository : CrudRepository<ProsecutorAssignment, Long> {

    /** История назначений по делу, свежие сверху. */
    fun findByCaseIdOrderByAssignedAtDesc(caseId: Long): List<ProsecutorAssignment>

    /** Действующее назначение по делу или `null`. */
    fun findByCaseIdAndEndedAtIsNull(caseId: Long): ProsecutorAssignment?

    /** Действующие назначения по нескольким делам — для списков. */
    fun findByCaseIdInAndEndedAtIsNull(caseIds: Collection<Long>): List<ProsecutorAssignment>

    /** Действующие назначения прокурора. */
    fun findByProsecutorIdAndEndedAtIsNull(prosecutorId: Long): List<ProsecutorAssignment>

    /** Число действующих назначений у нескольких прокуроров одним запросом — нагрузка в списке. */
    @Query("select a.prosecutorId as prosecutorId, count(a) as activeAssignments from ProsecutorAssignment a where a.prosecutorId in :prosecutorIds and a.endedAt is null group by a.prosecutorId")
    fun countActiveByProsecutorIds(@Param("prosecutorIds") prosecutorIds: Collection<Long>): List<ProsecutorLoadRow>
}

/** Доказательства. */
interface EvidenceRepository : JpaRepository<Evidence, Long> {

    /** Доказательства дела постранично, свежие сверху; у строк с одним временем порядок задаёт идентификатор. */
    fun findByCaseIdOrderByReceivedAtDescEvidenceIdDesc(caseId: Long, pageable: Pageable): Page<Evidence>

    /** Число доказательств дела — ярлык вкладки в карточке дела. */
    fun countByCaseId(caseId: Long): Long

    /**
     * Находит доказательство и блокирует его строку до конца транзакции.
     * Нужен для NFR-06: два параллельных запроса на передачу выстраиваются в очередь,
     * и второй уже видит нового держателя.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from Evidence e where e.evidenceId = :id")
    fun findByIdForUpdate(@Param("id") id: Long): Evidence?

    /** Не утерянные доказательства, срок хранения которых наступает в интервале дат. */
    fun findByLostAtIsNullAndStorageExpiresAtBetween(from: LocalDate, to: LocalDate): List<Evidence>
}

/** Файлы доказательств. */
interface EvidenceFileRepository : JpaRepository<EvidenceFile, Long> {

    /** Файлы доказательства, свежие сверху. */
    fun findByEvidenceIdOrderByUploadedAtDesc(evidenceId: Long): List<EvidenceFile>

    /** Число файлов у нескольких доказательств одним запросом — столбец «Файлов» в списках. */
    @Query("select f.evidenceId as evidenceId, count(f) as files from EvidenceFile f where f.evidenceId in :evidenceIds group by f.evidenceId")
    fun countByEvidenceIdIn(@Param("evidenceIds") evidenceIds: Collection<Long>): List<EvidenceFileCountRow>
}

/** Строка числа файлов списка: доказательство и число его файлов. */
interface EvidenceFileCountRow {
    val evidenceId: Long
    val files: Long
}

/**
 * Цепочка владения доказательством. Записывается только функцией этапа 2
 * `fn_transfer_evidence`, поэтому репозиторий только читает.
 */
interface EvidenceTransferRepository : CrudRepository<EvidenceTransfer, Long> {

    /** История передач доказательства в хронологическом порядке. */
    fun findByEvidenceIdOrderByTransferredAtAsc(evidenceId: Long): List<EvidenceTransfer>
}
