package ru.se.ifmo.presumption.security

import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.stereotype.Component
import ru.se.ifmo.presumption.exception.UnauthenticatedException

/**
 * Отвечает на вопрос «кто выполняет операцию».
 *
 * Единственный источник идентификатора сотрудника для сервисов: значение берётся
 * из контекста безопасности, а не из параметров запроса клиента.
 */
@Component
class CurrentEmployee {

    /** Сотрудник, выполнивший вход, или `null`, если запрос анонимный или идёт от системы. */
    fun principalOrNull(): EmployeePrincipal? =
        SecurityContextHolder.getDeferredContext().get().authentication?.principal as? EmployeePrincipal

    /** Сотрудник, выполнивший вход; для анонимного запроса — ошибка. */
    fun requirePrincipal(): EmployeePrincipal = principalOrNull() ?: throw UnauthenticatedException()

    /** Идентификатор сотрудника или `null`. */
    fun idOrNull(): Long? = principalOrNull()?.id

    /** Идентификатор сотрудника; для анонимного запроса — ошибка. */
    fun requireId(): Long = requirePrincipal().id

    /** Коды ролей сотрудника; у анонимного запроса — пусто. */
    fun roles(): Set<String> = principalOrNull()?.roles ?: emptySet()

    /** Есть ли у сотрудника хотя бы одна из указанных ролей. */
    fun hasAnyRole(vararg roles: String): Boolean = roles().any { it in roles }
}
