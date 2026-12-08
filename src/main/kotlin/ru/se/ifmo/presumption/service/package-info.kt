/**
 * Уровень бизнес-логики: правила предметной области, транзакции, проверки полномочий.
 *
 * Один сервис — один фрагмент предметной области (по прецедентам этапа 1):
 * `AuthService`, `AccountService`, `DictionaryService`, `CaseService`, `PersonService`,
 * `DeadlineService`, `EvidenceService`, `ProsecutorService`, `HearingService`,
 * `VerdictService`, `ArchiveService`, `StatisticsService`, `NotificationService`, `AuditService`.
 * `CaseMapper`, `EvidenceMapper`, `HearingMapper` строят представления для ответов.
 *
 * Правила слоя:
 *  - нет SQL и EntityManager — только `repository`, `dbfn`, `storage`
 *    (из `EntityManager` используется только `refresh()` после вызова функции этапа 2);
 *  - записывающие операции помечаются `@Transactional` (NFR-05);
 *  - роль проверяется через `@PreAuthorize`, право на объект — через `policy.CaseAccessPolicy` (NFR-03);
 *  - наружу отдаются DTO, а не сущности.
 */
package ru.se.ifmo.presumption.service
