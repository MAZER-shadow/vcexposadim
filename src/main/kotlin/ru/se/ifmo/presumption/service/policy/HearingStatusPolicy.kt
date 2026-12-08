package ru.se.ifmo.presumption.service.policy

import ru.se.ifmo.presumption.domain.enums.HearingStatus
import ru.se.ifmo.presumption.exception.BusinessRuleException

/**
 * Правила смены состояния заседания.
 *
 * Состояния из отчёта этапа 1: запланировано, подтверждено, проведено, перенесено, отменено.
 * Перенос меняет время той же записи и ставит статус «перенесено»; отменённое и
 * проведённое заседание не меняются.
 */
object HearingStatusPolicy {

    /** Проверяет допустимость перехода; иначе — ошибка с перечнем допустимых состояний. */
    fun requireMove(from: HearingStatus, to: HearingStatus) {
        if (to !in from.next()) {
            val allowed = from.next().joinToString(", ") { it.code }
            val hint = if (allowed.isEmpty()) "Заседание уже закрыто" else "Допустимые новые статусы: $allowed"
            throw BusinessRuleException("Недопустимый переход статуса заседания: ${from.code} -> ${to.code}. $hint")
        }
    }
}
