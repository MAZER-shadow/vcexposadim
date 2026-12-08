package ru.se.ifmo.presumption.repository

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.CrudRepository
import org.springframework.data.repository.Repository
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

/** Профили прокуроров. */
interface ProsecutorProfileRepository : JpaRepository<ProsecutorProfile, Long> {

    /** Профили нескольких сотрудников одним запросом. */
    fun findByEmployeeIdIn(employeeIds: Collection<Long>): List<ProsecutorProfile>
}

/** Специализации прокуроров. */
interface ProsecutorCategoryRepository : JpaRepository<ProsecutorCategory, ProsecutorCategoryId> {

    /** Категории, по которым специализируется прокурор. */
    fun findByIdEmployeeId(employeeId: Long): List<ProsecutorCategory>

    /** Удалить все категории прокурора — перед сохранением нового набора. */
    fun deleteByIdEmployeeId(employeeId: Long)

    /** Коды категорий прокурора одним запросом. */
    @Query("select c.code from ProsecutorCategory pc join CaseCategory c on c.categoryId = pc.id.categoryId where pc.id.employeeId = :employeeId")
    fun findCategoryCodes(@Param("employeeId") employeeId: Long): List<String>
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

    /** Текущая нагрузка прокурора — число действующих назначений. */
    fun countByProsecutorIdAndEndedAtIsNull(prosecutorId: Long): Long
}

/** Доказательства. */
interface EvidenceRepository : JpaRepository<Evidence, Long> {

    /** Доказательства дела, свежие сверху. */
    fun findByCaseIdOrderByReceivedAtDesc(caseId: Long): List<Evidence>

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
}

/**
 * Цепочка владения доказательством. Записывается только функцией этапа 2
 * `fn_transfer_evidence`, поэтому репозиторий только читает.
 */
interface EvidenceTransferRepository : CrudRepository<EvidenceTransfer, Long> {

    /** История передач доказательства в хронологическом порядке. */
    fun findByEvidenceIdOrderByTransferredAtAsc(evidenceId: Long): List<EvidenceTransfer>
}
