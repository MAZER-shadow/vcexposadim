/**
 * Spring Data JPA: запись и чтение таблиц, для которых на этапе 2 нет pl/pgsql-функции.
 *
 * Таблицы, которыми владеют функции и триггеры этапа 2, здесь только читаются: их репозитории
 * наследуют `CrudRepository` без методов изменения — `evidence_transfers`,
 * `prosecutor_assignments`, `case_status_history`, `audit_log`.
 */
package ru.se.ifmo.presumption.repository
