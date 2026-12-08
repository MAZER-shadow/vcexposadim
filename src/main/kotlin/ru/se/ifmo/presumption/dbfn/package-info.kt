/**
 * Репозитории для вызова pl/pgsql-функций и процедуры, созданных на этапе 2.
 *
 * Требование этапа 3: эти функции обязаны использоваться и не заменяются аналогичными
 * запросами. Поэтому все вызовы собраны в одном месте. Каждый репозиторий — интерфейс
 * Spring Data с native query: Hibernate выполняет его как обычный SQL и сам сбрасывает
 * незаписанные изменения перед запросом.
 *
 *  - `fn_recommend_prosecutor(case_id)`
 *  - `fn_assign_prosecutor(case_id, prosecutor_id, assigned_by, reason)`
 *  - `fn_transfer_evidence(evidence_id, to_employee_id, to_location, note)`
 *  - `fn_search_archive(article, judge, outcome, year, min_months, max_months)` — два последних
 *    параметра необязательные, добавлены под FR-20
 *  - `CALL pr_generate_deadline_notifications(as_of)`
 *
 * Здесь же `NotificationSignalRepository` — сигнал `pg_notify` для мгновенного обновления
 * интерфейса («Приложение Б» отчёта этапа 1 — раздел отчёта о реализации уведомлений)
 * и `DbErrorTranslator` — переводит ошибки СУБД в доменные исключения.
 */
package ru.se.ifmo.presumption.dbfn
