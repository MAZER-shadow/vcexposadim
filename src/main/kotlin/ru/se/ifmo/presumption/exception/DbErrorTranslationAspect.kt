package ru.se.ifmo.presumption.exception

import org.aspectj.lang.ProceedingJoinPoint
import org.aspectj.lang.annotation.Around
import org.aspectj.lang.annotation.Aspect
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.dao.DataAccessException
import org.springframework.stereotype.Component
import ru.se.ifmo.presumption.dbfn.DbErrorTranslator

/**
 * Переводит ошибки СУБД в доменные исключения для всех сервисов.
 *
 * Ошибка ограничения часто всплывает не при сохранении, а при фиксации транзакции,
 * то есть уже после возврата из метода сервиса. Поэтому аспект стоит внешним
 * относительно транзакции: он получает и ошибку фиксации, и ошибку самой операции.
 *
 * `@within(...)` выбирает классы, помеченные `@Service`, — то есть всю бизнес-логику.
 */
@Aspect
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class DbErrorTranslationAspect(private val translator: DbErrorTranslator) {

    /** Оборачивает каждый вызов метода сервиса переводом ошибок СУБД. */
    @Around("@within(org.springframework.stereotype.Service)")
    fun translateDatabaseErrors(joinPoint: ProceedingJoinPoint): Any? =
        try {
            joinPoint.proceed()
        } catch (e: DataAccessException) {
            throw translator.translate(e)
        }
}
