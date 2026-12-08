/**
 * Аутентификация и авторизация (Spring Security).
 *
 * Учётные записи — таблица `employees`, роли — справочник `roles` и связь `employee_roles`.
 * Роли в сессии не кэшируются, а собираются из БД на каждый запрос: блокировка учётной
 * записи и смена роли действуют уже на следующем запросе (FR-02).
 *
 *  - `EmployeePrincipal`, `EmployeeUserDetailsService` — сотрудник и загрузка его по логину;
 *  - `CurrentEmployee` — единственный источник идентификатора сотрудника для сервисов;
 *  - `EmployeeSessionContextRepository` — сессия и сборка контекста безопасности из базы;
 *  - `RestResponses`, `CsrfCookieFilter` — ответы об отказе в JSON и выдача CSRF-cookie.
 */
package ru.se.ifmo.presumption.security
