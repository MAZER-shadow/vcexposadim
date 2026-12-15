package ru.se.ifmo.presumption.service

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import ru.se.ifmo.presumption.dbfn.ArchiveFunctionRepository
import ru.se.ifmo.presumption.domain.entity.ArchiveRecord
import ru.se.ifmo.presumption.domain.enums.VerdictOutcome
import ru.se.ifmo.presumption.dto.ArchiveRecordView
import ru.se.ifmo.presumption.dto.ArchiveRowView
import ru.se.ifmo.presumption.dto.ArchiveSearchRequest
import ru.se.ifmo.presumption.dto.PageResponse
import ru.se.ifmo.presumption.dto.toResponse
import ru.se.ifmo.presumption.exception.ValidationException
import ru.se.ifmo.presumption.repository.ArchiveRecordRepository
import ru.se.ifmo.presumption.service.policy.CaseAccessPolicy

/**
 * Архив завершённых дел (UC-6): архивная запись и поиск.
 *
 * Архивную запись создаёт функция этапа 2 `fn_record_verdict` вместе с итоговым приговором.
 * Поиск выполняет функция этапа 2 `fn_search_archive`: все фильтры, включая срок
 * наказания, применяются внутри неё. Архив доступен в пределах полномочий сотрудника:
 * запись и результаты поиска отдаются только по делам, которые сотрудник вправе читать.
 */
@Service
class ArchiveService(
    private val archive: ArchiveRecordRepository,
    private val functions: ArchiveFunctionRepository,
    private val caseService: CaseService,
    private val access: CaseAccessPolicy,
    private val dictionary: DictionaryService,
) {

    /** Архивная запись дела или `null`, если дело не в архиве. */
    @Transactional(readOnly = true)
    fun getByCase(caseId: Long): ArchiveRecordView? {
        access.requireRead(caseService.getEntity(caseId))
        return archive.findByCaseId(caseId)?.let { toView(it, caseService.caseNumbers(listOf(caseId))[caseId] ?: "") }
    }

    /** Поиск по архиву (FR-20) постранично: каждая строка удовлетворяет всем фильтрам и доступна сотруднику. */
    @Transactional(readOnly = true)
    fun search(request: ArchiveSearchRequest): PageResponse<ArchiveRowView> {
        val min = request.minMonths
        val max = request.maxMonths
        if (min != null && max != null && min > max) throw ValidationException("Минимальный срок наказания больше максимального")
        val outcome = request.outcome?.trim()?.ifBlank { null }
        if (outcome != null && VerdictOutcome.entries.none { it.code == outcome }) {
            throw ValidationException("Результат приговора: conviction, acquittal или dismissal")
        }

        val pageable = request.paging().toPageable()
        // Право доступа применяется в запросе, до разбиения на страницы: страница выходит полной,
        // а «всего» считает только доступные сотруднику дела. У кого доступных дел нет, запроса нет
        val readable = access.readableCaseIds()
        if (readable != null && readable.isEmpty()) return PageResponse(emptyList(), pageable.pageNumber, pageable.pageSize, 0, 0)

        return functions.search(
            request.articleCode?.trim()?.ifBlank { null },
            request.judgeId,
            outcome,
            request.year,
            min,
            max,
            seesAll = readable == null,
            readableIds = readable ?: listOf(-1L),
            pageable,
        ).toResponse {
            ArchiveRowView(
                caseId = it.caseId,
                archiveNumber = it.archiveNumber,
                caseNumber = it.caseNumber,
                articleCode = it.articleCode,
                verdictDate = it.verdictDate,
                outcome = it.outcome,
                imprisonmentMonths = it.imprisonmentMonths,
                judgeName = it.judgeName,
            )
        }
    }

    private fun toView(record: ArchiveRecord, caseNumber: String) = ArchiveRecordView(
        id = record.archiveId!!,
        caseId = record.caseId,
        caseNumber = caseNumber,
        verdictId = record.verdictId,
        archiveNumber = record.archiveNumber,
        archivedAt = record.archivedAt,
        archivedByEmployeeId = record.archivedBy,
        archivedByEmployeeName = dictionary.employeeName(record.archivedBy),
        annotation = record.annotation,
    )
}
