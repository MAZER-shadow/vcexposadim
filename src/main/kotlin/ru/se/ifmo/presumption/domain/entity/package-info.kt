/**
 * JPA-сущности — по одной на таблицу отчёта этапа 2:
 *
 *  - учётные записи и справочники: `Department`, `Role`, `Employee`, `EmployeeRole`,
 *    `Person`, `CaseCategory`, `CaseStatus`, `ProceduralRole`, `EvidenceType`;
 *  - дела и участники: `CriminalCase`, `CasePerson`, `CaseDeadline`, `CaseStatusHistory`;
 *  - прокуроры: `ProsecutorProfile`, `ProsecutorCategory`, `ProsecutorAssignment`;
 *  - доказательства: `Evidence`, `EvidenceFile`, `EvidenceTransfer`;
 *  - заседания: `Courtroom`, `Hearing`, `HearingParticipant`, `HearingDocument`, `HearingHistory`;
 *  - уведомления: `Notification`, `UserNotification`;
 *  - решения и аудит: `Verdict`, `ArchiveRecord`, `AuditLogEntry`.
 *
 * Составные ключи — `@EmbeddedId`. Внешние ключи — поля `Long`, без объектных связей.
 * Совпадение маппинга со схемой проверяется при старте (`ddl-auto: validate`).
 */
package ru.se.ifmo.presumption.domain.entity
