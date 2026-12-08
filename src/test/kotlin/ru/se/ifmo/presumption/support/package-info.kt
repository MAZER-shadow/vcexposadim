/**
 * Вспомогательный код тестов.
 *
 *  - [PostgresTestConfig] — контейнер PostgreSQL, подключённый к источнику данных;
 *  - `@WithEmployee("orlova")` — выполняет тест от имени сотрудника из БД
 *    (настоящий `EmployeePrincipal`, а не заглушка Spring Security);
 *  - `DbCleaner` — очистка таблиц между тестами.
 */
package ru.se.ifmo.presumption.support
