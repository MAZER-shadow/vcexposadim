package ru.se.ifmo.presumption.dbfn

import org.springframework.data.jpa.repository.Query
import org.springframework.data.jpa.repository.query.Procedure
import org.springframework.data.repository.Repository
import org.springframework.data.repository.query.Param
import ru.se.ifmo.presumption.domain.entity.ArchiveRecord
import ru.se.ifmo.presumption.domain.entity.CaseDeadline
import ru.se.ifmo.presumption.domain.entity.EvidenceTransfer
import ru.se.ifmo.presumption.domain.entity.Hearing
import ru.se.ifmo.presumption.domain.entity.ProsecutorAssignment
import ru.se.ifmo.presumption.domain.entity.UserNotification
import ru.se.ifmo.presumption.domain.entity.Verdict
import java.time.Instant
import java.time.LocalDate

/*
 * Репозитории для вызова pl/pgsql-функций и процедуры этапа 2.
 *
 * Требование этапа 3: эти функции обязаны использоваться и не заменяются аналогичными
 * запросами. Поэтому каждый вызов собран здесь и больше нигде. Все запросы — native query:
 * Hibernate выполняет их как обычный SQL и сам сбрасывает незаписанные изменения перед запросом.
 */

/** Строка результата `fn_recommend_prosecutor`: кандидат и его нагрузка. */
interface ProsecutorCandidateRow {
    val prosecutorId: Long
    val fullName: String
    val activeCases: Long
    val maxActiveCases: Int
    val specializationMatch: Boolean
}

/** Функции подбора и назначения прокурора (UC-4). */
interface ProsecutorFunctionRepository : Repository<ProsecutorAssignment, Long> {

    /** FR-13: доступные прокуроры для дела с нагрузкой и совпадением специализации. */
    @Query(nativeQuery = true, value = "SELECT * FROM fn_recommend_prosecutor(:caseId)")
    fun recommend(@Param("caseId") caseId: Long): List<ProsecutorCandidateRow>

    /**
     * FR-14: назначает прокурора на дело и возвращает идентификатор назначения.
     * [assignedBy] — всегда текущий сотрудник из сессии, а не значение из запроса клиента.
     */
    @Query(nativeQuery = true, value = "SELECT fn_assign_prosecutor(:caseId, :prosecutorId, :assignedBy, :reason)")
    fun assign(
        @Param("caseId") caseId: Long,
        @Param("prosecutorId") prosecutorId: Long,
        @Param("assignedBy") assignedBy: Long,
        @Param("reason") reason: String?,
    ): Long
}

/** Функция передачи доказательства (UC-3). */
interface EvidenceFunctionRepository : Repository<EvidenceTransfer, Long> {

    /** FR-08: создаёт запись о передаче и возвращает её идентификатор; держателя меняют триггеры. */
    @Query(nativeQuery = true, value = "SELECT fn_transfer_evidence(:evidenceId, :toEmployeeId, :toLocation, :note)")
    fun transfer(
        @Param("evidenceId") evidenceId: Long,
        @Param("toEmployeeId") toEmployeeId: Long,
        @Param("toLocation") toLocation: String,
        @Param("note") note: String?,
    ): Long
}

/** Функция планирования заседания (UC-5). */
interface HearingFunctionRepository : Repository<Hearing, Long> {

    /**
     * FR-16, FR-17: создаёт заседание, участников из лиц дела и уведомления участникам;
     * возвращает идентификатор заседания. [createdBy] — текущий сотрудник из сессии.
     */
    @Query(
        nativeQuery = true,
        value = "SELECT fn_plan_hearing(:caseId, :judgeId, :courtroomId, :startsAt, :endsAt, :createdBy)",
    )
    fun plan(
        @Param("caseId") caseId: Long,
        @Param("judgeId") judgeId: Long,
        @Param("courtroomId") courtroomId: Long,
        @Param("startsAt") startsAt: Instant,
        @Param("endsAt") endsAt: Instant,
        @Param("createdBy") createdBy: Long,
    ): Long
}

/** Функция регистрации итогового приговора (UC-6). */
interface VerdictFunctionRepository : Repository<Verdict, Long> {

    /**
     * FR-19: сохраняет итоговый приговор, завершает дело, создаёт архивную запись
     * и переводит дело в архив; возвращает идентификатор приговора.
     * [judgeId] — всегда текущий сотрудник из сессии.
     */
    @Query(
        nativeQuery = true,
        value = "SELECT fn_record_verdict(:caseId, :judgeId, :verdictDate, :outcome, :summary, " +
            ":penaltyDescription, :imprisonmentMonths, :effectiveDate, :documentPath)",
    )
    fun recordVerdict(
        @Param("caseId") caseId: Long,
        @Param("judgeId") judgeId: Long,
        @Param("verdictDate") verdictDate: LocalDate,
        @Param("outcome") outcome: String,
        @Param("summary") summary: String,
        @Param("penaltyDescription") penaltyDescription: String?,
        @Param("imprisonmentMonths") imprisonmentMonths: Int?,
        @Param("effectiveDate") effectiveDate: LocalDate?,
        @Param("documentPath") documentPath: String?,
    ): Long
}

/** Строка результата `fn_search_archive`: архивная карточка дела. */
interface ArchiveRow {
    val archiveNumber: String
    val caseNumber: String
    val articleCode: String
    val verdictDate: LocalDate
    val outcome: String
    val imprisonmentMonths: Int?
    val judgeName: String
}

/** Функция поиска по архиву (UC-6). */
interface ArchiveFunctionRepository : Repository<ArchiveRecord, Long> {

    /**
     * FR-20: поиск архивных дел по статье, судье, результату, году и сроку наказания.
     * Все параметры необязательные; фильтрация выполняется внутри функции.
     */
    @Query(
        nativeQuery = true,
        value = "SELECT * FROM fn_search_archive(:articleCode, :judgeId, :outcome, :year, :minMonths, :maxMonths)",
    )
    fun search(
        @Param("articleCode") articleCode: String?,
        @Param("judgeId") judgeId: Long?,
        @Param("outcome") outcome: String?,
        @Param("year") year: Int?,
        @Param("minMonths") minMonths: Int?,
        @Param("maxMonths") maxMonths: Int?,
    ): List<ArchiveRow>
}

/** Процедура напоминаний по контрольным срокам (UC-7). */
interface DeadlineProcedureRepository : Repository<CaseDeadline, Long> {

    /** FR-06: отмечает просроченные сроки и создаёт уведомления без повторов. */
    @Procedure(procedureName = "pr_generate_deadline_notifications")
    fun generateNotifications()
}

/** Сигнал для мгновенного обновления интерфейса («Приложение Б» отчёта этапа 1). */
interface NotificationSignalRepository : Repository<UserNotification, Long> {

    /**
     * Отправляет идентификатор созданного уведомления в канал `presumption_notifications`.
     * Вызывается в той же транзакции, что и вставка записи; приведение к `text` обязательно,
     * иначе колонка `void` приходит как `PGobject`.
     */
    @Query(nativeQuery = true, value = "SELECT pg_notify('presumption_notifications', :payload)::text")
    fun publish(@Param("payload") payload: String): String?
}
