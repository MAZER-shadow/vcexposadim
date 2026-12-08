package ru.se.ifmo.presumption.service

import jakarta.persistence.EntityManager
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.multipart.MultipartFile
import ru.se.ifmo.presumption.dbfn.VerdictFunctionRepository
import ru.se.ifmo.presumption.domain.entity.Verdict
import ru.se.ifmo.presumption.domain.enums.CaseStatusCode
import ru.se.ifmo.presumption.domain.enums.VerdictOutcome
import ru.se.ifmo.presumption.dto.RegisterVerdictRequest
import ru.se.ifmo.presumption.dto.VerdictView
import ru.se.ifmo.presumption.exception.BusinessRuleException
import ru.se.ifmo.presumption.exception.ConflictException
import ru.se.ifmo.presumption.exception.ValidationException
import ru.se.ifmo.presumption.repository.VerdictRepository
import ru.se.ifmo.presumption.security.CurrentEmployee
import ru.se.ifmo.presumption.service.policy.CaseAccessPolicy
import ru.se.ifmo.presumption.storage.FileStorageService
import java.time.LocalDate

/**
 * Приговор — итоговое судебное решение по делу (FR-19).
 *
 * Приговор регистрирует судья, и он же указывается в записи: идентификатор судьи берётся
 * из сессии, а не из запроса. Регистрацию выполняет функция этапа 2 `fn_record_verdict`:
 * она сохраняет приговор, завершает дело, создаёт архивную запись и переводит дело в архив.
 * Приговор не меняет процессуальный статус лиц — презумпция невиновности (FR-23).
 */
@Service
class VerdictService(
    private val verdicts: VerdictRepository,
    private val functions: VerdictFunctionRepository,
    private val cases: CaseService,
    private val dictionary: DictionaryService,
    private val current: CurrentEmployee,
    private val access: CaseAccessPolicy,
    private val storage: FileStorageService,
    private val em: EntityManager,
) {

    /** Итоговый приговор по делу или `null`, если приговора ещё нет. Дело должно быть доступно сотруднику. */
    @Transactional(readOnly = true)
    fun getByCase(caseId: Long): VerdictView? {
        val case = cases.getEntity(caseId)
        access.requireRead(case)
        return verdicts.findByCaseIdAndIsFinalTrue(caseId)?.let { toView(it, case.caseNumber) }
    }

    /**
     * Регистрирует итоговый приговор функцией этапа 2 `fn_record_verdict`: дело завершается
     * и попадает в архив одной операцией. При необходимости к приговору прикрепляется документ.
     */
    @PreAuthorize("hasRole('JUDGE')")
    @Transactional
    fun register(caseId: Long, request: RegisterVerdictRequest, document: MultipartFile?): VerdictView {
        val me = current.requireId()
        val case = cases.getEntity(caseId)
        if (dictionary.status(case.statusId).code != CaseStatusCode.HEARING.code) {
            throw BusinessRuleException("Приговор выносится по делу, находящемуся в судебном рассмотрении (статус hearing)")
        }
        if (verdicts.findByCaseIdAndIsFinalTrue(caseId) != null) {
            throw ConflictException("Для дела уже зарегистрирован итоговый приговор")
        }

        val outcome = VerdictOutcome.entries.firstOrNull { it.code == request.outcome.trim() }
            ?: throw ValidationException("Результат приговора: conviction, acquittal или dismissal")
        val penalty = request.penaltyDescription?.trim()?.ifBlank { null }
        if (outcome == VerdictOutcome.CONVICTION && penalty == null) throw ValidationException("Для обвинительного приговора укажите наказание")
        if (outcome != VerdictOutcome.CONVICTION && request.imprisonmentMonths != null) {
            throw ValidationException("Срок лишения свободы указывается только для обвинительного приговора")
        }
        if (request.effectiveDate != null && request.effectiveDate.isBefore(request.verdictDate)) {
            throw ValidationException("Дата вступления в силу не может быть раньше даты приговора")
        }
        // Ту же проверку выполняет функция этапа 2; здесь она даёт понятный отказ до обращения к базе
        if (request.verdictDate.isAfter(LocalDate.now())) throw ValidationException("Дата приговора не может быть в будущем")

        val documentPath = document?.takeIf { !it.isEmpty }?.let {
            storage.store(it.bytes, it.originalFilename ?: "verdict", it.contentType ?: "application/octet-stream", "verdict").storagePath
        }

        val verdictId = try {
            functions.recordVerdict(
                caseId, me, request.verdictDate, outcome.code, request.summary.trim(),
                penalty, request.imprisonmentMonths, request.effectiveDate, documentPath,
            )
        } catch (e: RuntimeException) {
            documentPath?.let(storage::delete)
            throw e
        }

        // Функция изменила дело: перечитываем, иначе в памяти останется прежний статус
        em.refresh(case)
        val saved = verdicts.findById(verdictId).orElse(null)
            ?: throw IllegalStateException("Приговор не найден после функции этапа 2 fn_record_verdict")
        return toView(saved, case.caseNumber)
    }

    private fun toView(verdict: Verdict, caseNumber: String) = VerdictView(
        id = verdict.verdictId!!,
        caseId = verdict.caseId,
        caseNumber = caseNumber,
        judgeId = verdict.judgeId,
        judgeName = dictionary.employeeName(verdict.judgeId) ?: "",
        verdictDate = verdict.verdictDate,
        outcome = verdict.outcome.code,
        penaltyDescription = verdict.penaltyDescription,
        imprisonmentMonths = verdict.imprisonmentMonths,
        summary = verdict.summary,
        final = verdict.isFinal,
        effectiveDate = verdict.effectiveDate,
        documentAttached = verdict.documentPath != null,
    )
}
