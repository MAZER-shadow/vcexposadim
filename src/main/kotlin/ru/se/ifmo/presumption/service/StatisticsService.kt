package ru.se.ifmo.presumption.service

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import ru.se.ifmo.presumption.domain.enums.VerdictOutcome
import ru.se.ifmo.presumption.dto.JudgeStatisticsView
import ru.se.ifmo.presumption.dto.StatisticsView
import ru.se.ifmo.presumption.exception.ValidationException
import ru.se.ifmo.presumption.repository.VerdictRepository
import java.time.LocalDate

/**
 * Аналитика по завершённым делам (FR-21): число дел, доли исходов и средний срок
 * наказания по судьям за выбранный период.
 *
 * Доли считаются от числа приговоров судьи за период; средний срок — только по
 * приговорам, где срок назначен.
 */
@Service
class StatisticsService(
    private val verdicts: VerdictRepository,
    private val dictionary: DictionaryService,
) {

    /** Показатели каждого судьи за период с [from] по [to] включительно. */
    @Transactional(readOnly = true)
    fun summary(from: LocalDate, to: LocalDate): StatisticsView {
        if (to.isBefore(from)) throw ValidationException("Конец периода не может быть раньше начала")

        val rows = verdicts.findByVerdictDateBetweenOrderByVerdictDate(from, to)
        val names = dictionary.employeeNames(rows.map { it.judgeId }.distinct())

        val byJudge = rows.groupBy { it.judgeId }.map { (judgeId, judgeRows) ->
            val cases = judgeRows.size
            val convictions = judgeRows.count { it.outcome == VerdictOutcome.CONVICTION }
            val acquittals = judgeRows.count { it.outcome == VerdictOutcome.ACQUITTAL }
            val dismissals = judgeRows.count { it.outcome == VerdictOutcome.DISMISSAL }
            val terms = judgeRows.mapNotNull { it.imprisonmentMonths }
            JudgeStatisticsView(
                judgeId = judgeId,
                judgeName = names[judgeId] ?: "",
                cases = cases,
                convictions = convictions,
                acquittals = acquittals,
                dismissals = dismissals,
                convictionShare = share(convictions, cases),
                acquittalShare = share(acquittals, cases),
                dismissalShare = share(dismissals, cases),
                averageImprisonmentMonths = if (terms.isEmpty()) null else terms.average(),
            )
        }.sortedByDescending { it.cases }

        return StatisticsView(from = from, to = to, totalCases = rows.size, judges = byJudge)
    }

    private fun share(part: Int, total: Int): Double? = if (total == 0) null else part.toDouble() / total
}
