/**
 * Интеграционные сценарии: `@SpringBootTest` + контейнер PostgreSQL.
 *
 * Отправная точка — [ApplicationIT]: поднимает приложение целиком и проверяет,
 * что источник данных подключён к контейнеру и Liquibase применил ченджлог.
 * Остальные классы (по одному на фрагмент предметной области) добавляются по плану:
 * `MigrationIT`, `AuthIT`, `CaseIT`, `ProsecutorAssignmentIT`, `EvidenceTransferIT`,
 * `HearingIT`, `VerdictIT`, `ArchiveSearchIT`, `DeadlineIT`, `AuditIT`.
 *
 * Тесты не помечаются `@Transactional`: проверка «операция отклонена» ломает общую
 * транзакцию. Очистка между тестами — `TRUNCATE … CASCADE`.
 */
package ru.se.ifmo.presumption.integration
