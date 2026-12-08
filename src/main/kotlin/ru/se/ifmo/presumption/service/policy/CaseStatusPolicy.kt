package ru.se.ifmo.presumption.service.policy

import ru.se.ifmo.presumption.domain.enums.CaseStatusCode
import ru.se.ifmo.presumption.exception.BusinessRuleException

/**
 * Правила смены статуса дела (FR-04).
 *
 * Стадии идут строго по очереди, как в отчёте этапа 1: регистрация, расследование,
 * передача в суд, рассмотрение, завершение, архивирование. Та же последовательность
 * проверяет триггер этапа 2 `fn_check_case_status`; политика даёт понятное сообщение
 * до обращения к базе.
 */
object CaseStatusPolicy {

    /** Единственно возможный следующий статус; `null`, если дело уже в архиве. */
    fun next(from: CaseStatusCode): CaseStatusCode? = when (from) {
        CaseStatusCode.REGISTERED -> CaseStatusCode.INVESTIGATION
        CaseStatusCode.INVESTIGATION -> CaseStatusCode.TRANSFERRED_TO_COURT
        CaseStatusCode.TRANSFERRED_TO_COURT -> CaseStatusCode.HEARING
        CaseStatusCode.HEARING -> CaseStatusCode.COMPLETED
        CaseStatusCode.COMPLETED -> CaseStatusCode.ARCHIVED
        CaseStatusCode.ARCHIVED -> null
    }

    /** Можно ли перейти из [from] в [to]. */
    fun canMove(from: CaseStatusCode, to: CaseStatusCode): Boolean = next(from) == to

    /** Бросает ошибку, если переход невозможен. */
    fun requireMove(from: CaseStatusCode, to: CaseStatusCode) {
        if (!canMove(from, to)) {
            val hint = next(from)?.let { "Допустимый следующий статус: ${it.code}" } ?: "Дело уже в архиве"
            throw BusinessRuleException("Недопустимый переход статуса дела: ${from.code} -> ${to.code}. $hint")
        }
    }
}
