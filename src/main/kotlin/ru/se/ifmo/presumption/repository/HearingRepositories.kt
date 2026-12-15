package ru.se.ifmo.presumption.repository

import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import ru.se.ifmo.presumption.domain.entity.Courtroom
import ru.se.ifmo.presumption.domain.entity.Hearing
import ru.se.ifmo.presumption.domain.entity.HearingDocument
import ru.se.ifmo.presumption.domain.entity.HearingHistory
import ru.se.ifmo.presumption.domain.entity.HearingParticipant
import ru.se.ifmo.presumption.domain.entity.HearingParticipantId
import ru.se.ifmo.presumption.domain.enums.HearingStatus
import java.time.Instant

/** Залы суда. */
interface CourtroomRepository : JpaRepository<Courtroom, Long> {

    /** Все активные залы по названию. */
    fun findByIsActiveTrueOrderByName(): List<Courtroom>

    /** Все залы: сначала активные, затем по названию — для администрирования залов. */
    fun findAllByOrderByIsActiveDescNameAsc(): List<Courtroom>
}

/** Заседания. */
interface HearingRepository : JpaRepository<Hearing, Long> {

    /** Заседания дела постранично в хронологическом порядке — вкладка карточки дела (FR-18). */
    fun findByCaseIdOrderByStartsAtAscHearingIdAsc(caseId: Long, pageable: Pageable): Page<Hearing>

    /** Число заседаний дела — ярлык вкладки в карточке дела. */
    fun countByCaseId(caseId: Long): Long

    /** Заседания нескольких дел — календарь для сотрудника с ограниченным доступом. */
    fun findByCaseIdInOrderByStartsAtAsc(caseIds: Collection<Long>): List<Hearing>

    /**
     * Календарь заседаний с фильтрами (FR-15). Любой фильтр может быть пустым.
     * Границы периода [from] и [to] всегда заданы: заседания, пересекающиеся с периодом.
     * Второй ключ сортировки — идентификатор: у заседаний с одним началом страницы иначе повторяли бы строки.
     */
    @Query(
        """
        select h from Hearing h
        where (:judgeId is null or h.judgeId = :judgeId)
          and (:courtroomId is null or h.courtroomId = :courtroomId)
          and (:caseId is null or h.caseId = :caseId)
          and (:status is null or h.status = :status)
          and h.endsAt > :from
          and h.startsAt < :to
        order by h.startsAt, h.hearingId
        """,
    )
    fun search(
        @Param("judgeId") judgeId: Long?,
        @Param("courtroomId") courtroomId: Long?,
        @Param("caseId") caseId: Long?,
        @Param("status") status: HearingStatus?,
        @Param("from") from: Instant,
        @Param("to") to: Instant,
        pageable: Pageable,
    ): Page<Hearing>
}

/** Участники заседаний и их явка. */
interface HearingParticipantRepository : JpaRepository<HearingParticipant, HearingParticipantId> {

    /** Участники заседания. */
    fun findByIdHearingId(hearingId: Long): List<HearingParticipant>
}

/** Документы заседаний. */
interface HearingDocumentRepository : JpaRepository<HearingDocument, Long> {

    /** Документы заседания в порядке добавления. */
    fun findByHearingIdOrderByUploadedAtAsc(hearingId: Long): List<HearingDocument>
}

/** История изменений заседаний — по одному событию на создание, перенос и отмену. */
interface HearingHistoryRepository : JpaRepository<HearingHistory, Long>
