// Разделы 5–8 и источники отчёта по третьему этапу.
const L = require("./lib");
const C = require("./content");

const { AlignmentType: A, Paragraph, TextRun } = require("docx");
const path = require("path");
const png = (name) => path.join(__dirname, "..", "..", "uml", "png", name);
const CENTER = A.CENTER;

// Счётчики общие с content.js: таблицы продолжают нумерацию.
const tcap = (text) => L.tableCaption(`Таблица ${L.nextTable()} — ${text}`);
const T = (title, columns, rows, options) => [tcap(title), L.table(columns, rows, options), L.gap()];

const section5 = () => [
    L.h1("5 Уровень бизнес-логики"),
    L.p("Бизнес-логика реализована сервисами Spring в пакете service. Сервис — граница транзакции: методы, меняющие данные, отмечены @Transactional, методы чтения — @Transactional(readOnly = true). Контроллеры тонкие: они проверяют запрос средствами Bean Validation и вызывают сервис. Сущности не покидают сервис: наружу передаются только объекты пакета dto, которые собирают мапперы CaseMapper, EvidenceMapper и HearingMapper."),
    L.h2("5.1 Сервисы"),
    L.p("Состав сервисов и их открытые операции приведён в таблице 12. Идентификатор сотрудника, выполняющего операцию, всегда берётся из сессии, а не из запроса клиента."),
    ...T("Сервисы уровня бизнес-логики", [
        { header: "Сервис", width: 22 },
        { header: "Открытые операции", width: 56 },
        { header: "Требования", width: 22 },
    ], [
        ["AuthService", "login, logout, me", "FR-01"],
        ["AccountService", "list, listActive, get, me, create, setBlocked, changeRoles, changePassword", "FR-02"],
        ["DictionaryService", "коды и названия справочников, имена сотрудников, all, courtrooms, createCourtroom, setCourtroomActive, createDepartment", "справочники, FR-12"],
        ["CaseService", "list, getCard, statusHistory, create, update, changeStatus, applyStatus", "FR-03, FR-04"],
        ["PersonService", "search, get, create, update, linkToCase, unlinkFromCase, listCasePersons, personCaseStatus", "FR-05, FR-23"],
        ["DeadlineService", "listByCase, create, complete, cancel", "FR-06"],
        ["EvidenceService", "listByCase, get, create, transfer, changeAdmissibility, registerLoss, attachFile, loadFile, createStorageExpiryNotifications", "FR-07 – FR-11"],
        ["ProsecutorService", "listProfiles, getProfile, updateProfile, recommend, assign, assignmentHistory", "FR-12 – FR-14"],
        ["HearingService", "calendar, get, listByCase, plan, reschedule, cancel, recordAttendance, recordResult, attachDocument, loadDocument", "FR-15 – FR-18"],
        ["VerdictService", "getByCase, register", "FR-19, FR-23"],
        ["ArchiveService", "getByCase, search", "FR-19, FR-20"],
        ["StatisticsService", "summary", "FR-21"],
        ["NotificationService", "myNotifications, markNotificationRead, myAlerts, markAlertRead, notifyHearingEvent, unreadCount", "FR-06, FR-11, FR-17"],
        ["AuditService", "list, objectHistory", "FR-22"],
    ], { size: 20 }),
    L.p("Помимо сервисов в пакет входят три маппера и пакет service.policy с правилами, которым не нужна база: CaseStatusPolicy и HearingStatusPolicy — чистые объекты с переходами статусов, CaseAccessPolicy — проверка права на конкретное дело."),
    L.h2("5.2 Правила предметной области"),
    L.p("Каждое правило реализовано там, где оно надёжнее всего выполняется: часть правил продублирована в базе и в сервисе — база страхует от обхода любым способом записи, сервис даёт понятный отказ до обращения к базе (таблица 13)."),
    ...T("Правила предметной области и место реализации", [
        { header: "Правило", width: 27 },
        { header: "Где реализовано", width: 40 },
        { header: "Почему", width: 33 },
    ], [
        ["Допустимый переход статуса дела (FR-04)", "триггер trg_case_status_check (fn_check_case_status) + CaseStatusPolicy", "база не даёт пропустить стадию даже прямым SQL; политика объясняет, какой статус допустим следующим"],
        ["Итоговый приговор до завершения дела, запись архива до архивирования", "триггер fn_check_case_status", "правило должно выполняться при любом способе записи"],
        ["Один итоговый приговор на дело", "частичный уникальный индекс ux_one_final_verdict + проверка в fn_record_verdict", "гарантия на уровне базы; функция даёт понятное сообщение"],
        ["Приговор — только по делу в судебном рассмотрении", "триггер статусов + VerdictService.register", "приговор выносится по делу, переданному в суд; сервис объясняет отказ"],
        ["Роль судьи и дата приговора", "триггер trg_verdict_check + fn_record_verdict + VerdictService", "то же: база страхует, сервис объясняет"],
        ["Запись архива ссылается на итоговый приговор того же дела", "триггер trg_archive_record_check", "целостность при любом способе записи"],
        ["Роль руководителя или администратора при назначении прокурора", "fn_assign_prosecutor + @PreAuthorize", "так задано в разделе 8 отчёта этапа 2"],
        ["Лимит нагрузки и специализация прокурора", "fn_recommend_prosecutor, fn_assign_prosecutor", "правила вычисляются на стороне СУБД одинаково для всех клиентов"],
        ["Текущий держатель при передаче доказательства (FR-08)", "триггеры trg_evidence_transfer_check и trg_evidence_transfer_apply + блокировка строки доказательства в EvidenceService", "блокировка нужна для NFR-06: две параллельные передачи дают один успех и один конфликт"],
        ["Конфликт судьи или зала в расписании (FR-16)", "ограничения EXCLUDE ex_hearing_judge_time, ex_hearing_room_time", "СУБД учитывает и незафиксированные строки, поэтому параллельные вставки не проходят обе (NFR-05)"],
        ["Переходы состояния заседания", "HearingStatusPolicy", "состояния отчёта этапа 1: запланировано → подтверждено, перенесено, отменено, проведено; из закрытого состояния выхода нет"],
        ["Неизменность истории передач и журнала аудита", "protect_transfer_history, trg_audit_protect; репозитории только читают", "NFR-12"],
        ["Обязательные поля и форматы", "Bean Validation на входе REST + NOT NULL и CHECK в базе", "понятное сообщение по полям и гарантия хранения"],
        ["Презумпция невиновности (FR-23)", "процессуальный статус — в case_persons, итог суда — в verdicts; представление показывает их рядом, но раздельно", "наличие статуса не означает виновности; приговор не меняет статус лица"],
    ], { size: 20 }),
    L.h2("5.3 Права доступа"),
    L.p("Каждый запрос проходит две проверки (NFR-03). Роль проверяется аннотацией @PreAuthorize на методе сервиса; право на конкретное дело — политикой CaseAccessPolicy: администратор, судья, секретарь суда, прокурорский руководитель и сотрудник хранения видят все дела, следователь — только свои, прокурор — только назначенные ему. Чтение любого объекта дела (карточка, участники, сроки, доказательства, заседания, история, приговор, архивная запись) требует права читать дело; результаты поиска по архиву и список дел лица отдаются только по доступным делам. Матрица доступа приведена в таблице 14."),
    ...T("Матрица доступа: операции и роли", [
        { header: "Операция", width: 34 },
        { header: "Разрешённые роли", width: 42 },
        { header: "Дополнительно", width: 24 },
    ], [
        ["Вход, выход, смена своего пароля", "все активные сотрудники", "заблокированная учётная запись не входит"],
        ["Чтение дел, лиц, доказательств, заседаний, приговора, архивной записи", "все роли", "следователь — свои дела, прокурор — назначенные ему"],
        ["Регистрация дела, изменение реквизитов, лица и участие, контрольные сроки", "следователь, администратор", "менять дело может следователь, который его ведёт"],
        ["Перевод дела: расследование, передача в суд", "следователь дела, администратор", "—"],
        ["Перевод дела на судебное рассмотрение", "секретарь суда, судья, администратор", "также происходит при планировании заседания"],
        ["Завершение и закрытие срока", "следователь, прокурор, прокурорский руководитель, администратор", "—"],
        ["Регистрация доказательства, файл, изменение допуска, утеря", "следователь, сотрудник хранения, администратор", "основание допуска обязательно (FR-09)"],
        ["Передача доказательства", "следователь, сотрудник хранения", "только текущий держатель — проверяет триггер"],
        ["Профиль прокурора, подбор и назначение", "прокурорский руководитель, администратор", "причина обязательна при выборе не первого кандидата"],
        ["Планирование, перенос, отмена заседания, явка", "секретарь суда, администратор", "заседание — по делу, переданному в суд"],
        ["Результат заседания; документы заседания", "судья, секретарь суда; для документов также администратор", "—"],
        ["Регистрация итогового приговора", "судья", "дело в судебном рассмотрении"],
        ["Поиск по архиву, архивная запись", "все роли", "в пределах доступных дел"],
        ["Статистика по судьям", "все сотрудники", "сводные показатели"],
        ["Уведомления", "все сотрудники", "только свои"],
        ["Журнал аудита", "администратор — весь журнал; остальные — свои действия", "NFR-12"],
        ["Учётные записи, роли, залы, подразделения", "администратор", "—"],
    ], { size: 20 }),
    L.h2("5.4 Транзакции и конкурентный доступ"),
    L.p("Операция сервиса выполняется в одной транзакции вместе со всеми её последствиями: при конфликте расписания не создаётся ничего — ни заседания, ни уведомлений (NFR-05; проверено тестом judgeConflictIsRejectedAndNothingIsSaved). Для конкурентных случаев применены механизмы СУБД, а не проверки в коде:"),
    ...L.bullets([
        "расписание заседаний защищают ограничения EXCLUDE: они видят строки, которые параллельная транзакция ещё не зафиксировала, поэтому два одновременных запроса на одно время у одного судьи дают один успех и один отказ (тест twoParallelHearingsForTheSameJudgeGiveOneSuccessAndOneConflict);",
        "передача доказательства блокирует строку доказательства (PESSIMISTIC_WRITE), после вызова функции обновляет состояние объекта из базы и опирается на триггеры этапа 2 — две параллельные передачи от одного исходного состояния дают один успех и один конфликт (тест twoParallelTransfersFromTheSameStateGiveOneSuccessAndOneConflict, NFR-06);",
        "после вызова функции этапа 2 сущности, которые она изменила, перечитываются (entityManager.refresh), потому что native-запрос не обновляет уже загруженные объекты.",
    ]),
    L.h2("5.5 Фоновые задачи и уведомления в реальном времени"),
    L.p("Задачи класса SystemJobs выполняются от имени системы. Каждые 15 минут процедура этапа 2 pr_generate_deadline_notifications отмечает просроченные сроки и создаёт напоминания за 3 дня и сообщения о нарушении срока (FR-06). Раз в сутки, в 9:00, создаётся напоминание держателю доказательства за 3 дня до истечения срока хранения — по одному на доказательство и сотрудника (FR-11). Обе задачи отключаются настройками app.scheduling.enabled и не выполняются в тестах."),
    L.p("Уведомления в реальном времени устроены по «Приложению Б». При создании, переносе или отмене заседания NotificationService в той же транзакции записывает уведомления сотрудникам в user_notification и отправляет сигнал pg_notify в канал presumption_notifications — в канале передаётся только идентификатор записи, без текста дела. Слушатель NotificationListener держит выделенное соединение с командой LISTEN, читает адресата по идентификатору и передаёт событие в поток SSE сотрудника (SseEmitterRegistry); браузер получает событие и перечитывает непрочитанные уведомления через REST. Поток открыт по адресу /api/notifications/stream, комментарий-«пинг» каждые 30 секунд не даёт прокси закрыть простой; после обрыва соединение слушателя открывается заново через 5 секунд, а уведомления не теряются, потому что остаются в таблице."),
    L.h2("5.6 Обработка ошибок"),
    L.p("Все ошибки REST передаются в JSON с кодом, понятным сообщением и идентификатором для журнала (NFR-09); сообщения не содержат паролей, SQL и трассировок. Соответствие исключений и ответов приведено в таблице 15."),
    ...T("Исключения приложения и ответы REST", [
        { header: "Ситуация", width: 36 },
        { header: "Исключение", width: 26 },
        { header: "Код в JSON", width: 22 },
        { header: "HTTP", width: 16, align: CENTER },
    ], [
        ["Объект не найден", "NotFoundException", "NOT_FOUND", "404"],
        ["Нет роли или права на объект", "ForbiddenException", "FORBIDDEN", "403"],
        ["Конфликт состояния (параллельная передача, дубликат)", "ConflictException", "CONFLICT", "409"],
        ["Нарушено правило предметной области, в том числе пришедшее из СУБД", "BusinessRuleException", "BUSINESS_RULE_VIOLATION", "422"],
        ["Запрос не прошёл проверку", "ValidationException; ошибки полей Bean Validation", "VALIDATION_FAILED (с перечнем полей)", "400"],
        ["Запрос без входа в систему", "UnauthenticatedException; AuthenticationException", "UNAUTHENTICATED", "401"],
        ["Изменяющий запрос без CSRF-токена", "Spring Security", "—", "403"],
        ["Метод не поддерживается адресом; адрес не найден", "HttpRequestMethodNotSupportedException; NoResourceFoundException", "METHOD_NOT_ALLOWED; NOT_FOUND", "405; 404"],
        ["Файл слишком большой", "MaxUploadSizeExceededException", "FILE_TOO_LARGE", "413"],
        ["Непредвиденная ошибка", "ApiExceptionHandler", "INTERNAL_ERROR (с идентификатором)", "500"],
    ], { size: 20 }),
];

const section6 = () => [
    L.h1("6 Тестирование"),
    L.h2("6.1 Подход"),
    L.p("Интеграционные тесты поднимают приложение целиком на настоящем PostgreSQL в контейнере Testcontainers: Liquibase создаёт схему с нуля, Hibernate проверяет соответствие сущностей схеме, сотрудники с ролями подставляются в контекст безопасности аннотацией @WithEmployee. HTTP-уровень проверяется через MockMvc, ограничения базы — прямым SQL в обход приложения, чтобы убедиться, что правило выполняет именно база. Правила переходов статусов проверяются юнит-тестами без базы. В тестовом профиле включено определение утечек соединений пула (порог 3 секунды): за все прогоны не найдено ни одной. Фоновые задачи и слушатель уведомлений в тестах отключены."),
    L.h2("6.2 Сценарии отчёта этапа 2"),
    L.p("Сценарии приёмки из раздела 10 отчёта этапа 2 выполнены как интеграционные тесты (таблица 16). Все они завершаются ожидаемым отказом, состояние базы после отказа не меняется."),
    ...T("Сценарии проверки модели отчёта этапа 2", [
        { header: "Сценарий (раздел 10 отчёта этапа 2)", width: 34 },
        { header: "Кто отклоняет операцию", width: 22 },
        { header: "Тест", width: 44 },
    ], [
        ["Создать дело с уже существующим case_number", "ограничение UNIQUE", "CaseIT.duplicateCaseNumberIsRejectedWithoutSaving"],
        ["Перевести дело из registered напрямую в archived", "триггер статусов", "CaseIT.caseCannotSkipStagesByTriggerOfStageTwo, caseCannotSkipStagesByPolicy"],
        ["Назначить прокурора от имени сотрудника без роли PROSECUTOR_HEAD или ADMIN", "fn_assign_prosecutor", "ProsecutorAssignmentIT.plainProsecutorCannotAssign"],
        ["Назначить недоступного прокурора или превысить max_active_cases", "fn_assign_prosecutor", "ProsecutorAssignmentIT.unavailableProsecutorIsRejectedByFunctionOfStageTwo, loadLimitIsEnforcedByFunctionOfStageTwo"],
        ["Передать доказательство не текущим держателем", "триггер передачи", "EvidenceIT.transferByNonHolderIsRejectedByTriggerOfStageTwo, nonHolderCannotTransferEvidence"],
        ["Создать пересекающиеся заседания в одном зале или для одного судьи", "ограничение EXCLUDE", "HearingIT.judgeConflictIsRejectedAndNothingIsSaved, roomConflictIsRejectedAndCancelledHearingFreesTheSlot, twoParallelHearingsForTheSameJudgeGiveOneSuccessAndOneConflict"],
        ["Архивировать дело без итогового приговора", "триггер статусов", "CaseIT.caseCannotSkipStagesByTriggerOfStageTwo; VerdictIT.verdictTriggerRequiresJudgeRoleAndArchiveTriggerRequiresSameCase"],
        ["Изменить или удалить запись из audit_log либо evidence_transfers", "триггеры неизменяемости", "AuditIT.auditEntriesCannotBeChangedOrDeletedEvenBySql; EvidenceIT.transferHistoryIsImmutable"],
        ["Создать архивную запись со ссылкой на приговор другого дела или повторный итоговый приговор", "триггер архива, частичный уникальный индекс", "VerdictIT.verdictTriggerRequiresJudgeRoleAndArchiveTriggerRequiresSameCase, secondFinalVerdictIsRejectedByUniqueIndex"],
    ], { size: 20 }),
    L.h2("6.3 Функции этапа 2 и требования этапа 1"),
    L.p("Помимо сценариев этапа 2 тесты проверяют, что функции и процедура вызываются приложением и выполняют свои проверки, а требования этапа 1 работают на объектах расширений (таблица 17)."),
    ...T("Проверка функций этапа 2 и требований этапа 1", [
        { header: "Что проверяется", width: 46 },
        { header: "Тесты", width: 54 },
    ], [
        ["В базе есть все шесть функций и процедура, 14 триггеров, 15 индексов, два ограничения EXCLUDE и расширение btree_gist; сущности соответствуют схеме", "ApplicationIT.schemaOfStageTwoIsInPlace"],
        ["fn_plan_hearing создаёт заседание, участников и уведомления лицам; сама проверяет время и роль составителя", "HearingIT.clerkPlansHearingParticipantsAreCopiedAndEmployeesAreNotified, planHearingFunctionChecksTimeAndCreatorRole, participantWhoseRoleHasEndedIsNotInvited"],
        ["fn_record_verdict регистрирует приговор, завершает дело, создаёт архивную запись и переводит дело в архив; отказывает не судье и по повторному приговору", "VerdictIT.judgeRegistersVerdictFunctionCompletesAndArchivesCase, verdictFunctionRejectsNonJudgeAndRepeatedVerdict, verdictIsRejectedOutsideHearingStage"],
        ["fn_recommend_prosecutor ставит совпадающую специализацию первой; нагрузка считается внутри функций", "ProsecutorAssignmentIT.recommendationPutsMatchingSpecializationFirst, headAssignsProsecutorAndReassignmentClosesPrevious"],
        ["fn_search_archive комбинирует все фильтры, включая срок наказания (FR-20); результаты ограничены полномочиями сотрудника", "ArchiveSearchIT.searchCombinesAllFilters, searchShowsOnlyCasesTheEmployeeMayRead"],
        ["Процедура создаёт напоминание и сообщение о нарушении по одному разу (FR-06)", "DeadlineIT.procedureCreatesReminderAndOverdueNoticeOnce"],
        ["FR-09: основание допуска обязательно, прежний статус попадает в аудит", "EvidenceIT.admissibilityChangeRequiresReasonAndKeepsHistoryInAudit"],
        ["FR-11: утерянное доказательство не передаётся, держатель получает уведомление; напоминание о сроке хранения создаётся один раз", "EvidenceIT.lostEvidenceCannotBeTransferredAndHolderGetsNotified, storageExpiryReminderIsCreatedOnce"],
        ["FR-17, FR-18: история заседания и уведомления без дублей; явка и результат заседания; документы заседания", "HearingIT.rescheduleKeepsHistoryAndNotifiesWithoutDuplicates, attendanceAndResultAreRecorded, judgeCannotPlanHearingButAttachesDocumentsAndRecordsResult"],
        ["FR-23: приговор не меняет процессуальный статус лица", "VerdictIT.presumptionOfInnocenceVerdictDoesNotChangeProceduralStatus"],
        ["FR-01, FR-02: сессия, неверный пароль, блокировка, смена роли со следующего запроса; CSRF", "AuthIT, HttpIT.loginRequiresCsrfAndThenProtectsChanges"],
        ["FR-22, NFR-12: аудит знает исполнителя, журнал не редактируется даже SQL", "CaseIT.auditLogKnowsWhoChangedTheCase, AuditIT"],
        ["NFR-03: следователь и прокурор видят только свои дела", "CaseIT.investigatorSeesOnlyOwnCases, investigatorOfAnotherCaseCannotReadOrChangeIt, personCaseStatusHidesCasesTheEmployeeMayNotRead; ProsecutorAssignmentIT.prosecutorSeesOnlyAssignedCases"],
        ["NFR-09: понятные JSON-ответы на 401, 403, 405, 404, 400; у каждой операции в Swagger есть описание", "HttpIT.anonymousGetsJson401AndSwaggerIsOpen, clientMistakesGetClearJsonAnswers, everyOperationInApiDocsHasSummary"],
        ["Правила переходов статусов дела и заседания — без базы", "CaseStatusPolicyTest, HearingStatusPolicyTest"],
    ], { size: 20 }),
    L.h2("6.4 Результаты"),
    L.p("Чистая сборка ./gradlew build выполняет все 74 теста: 65 интеграционных и 9 юнит-тестов, ни одного падения (таблица 18)."),
    ...T("Состав и результаты тестов", [
        { header: "Класс тестов", width: 30 },
        { header: "Тестов", width: 12, align: CENTER },
        { header: "Что проверяет", width: 58 },
    ], [
        ["ApplicationIT", "3", "Приложение стартует на контейнере; схема этапа 2, функции, триггеры, индексы, ограничения; справочники"],
        ["CaseIT", "10", "Регистрация и стадии дела, уникальность номера, доступ к чужому делу и к списку дел лица, аудит"],
        ["DeadlineIT", "1", "Процедура напоминаний по срокам"],
        ["EvidenceIT", "10", "Передача доказательства, цепочка владения, параллельная передача, файлы, допуск, утеря, срок хранения"],
        ["ProsecutorAssignmentIT", "6", "Рекомендация, назначение, лимит нагрузки, доступность, роли"],
        ["HearingIT", "11", "Планирование, расписание и EXCLUDE, параллельные заседания, уведомления, явка, результат, документы"],
        ["VerdictIT", "10", "fn_record_verdict, архив, повторный приговор, роли, FR-23"],
        ["ArchiveSearchIT", "3", "Поиск по архиву, фильтры, полномочия"],
        ["StatisticsIT", "2", "Статистика по судьям"],
        ["AuditIT", "2", "Журнал аудита: доступность ролям и неизменяемость"],
        ["AuthIT", "3", "Вход, блокировка, смена роли"],
        ["HttpIT", "4", "HTTP-уровень: CSRF, JSON-ошибки, Swagger"],
        ["CaseStatusPolicyTest, HearingStatusPolicyTest", "9", "Правила переходов статусов — юнит-тесты"],
        ["Итого", "74", "65 интеграционных и 9 юнит-тестов, падений нет"],
    ], { size: 20 }),
    L.h2("6.5 Проверка собранного приложения"),
    L.p("Собранный JAR запускался рядом с временной базой PostgreSQL в демонстрационном режиме (профиль demo). Настоящими HTTP-запросами выполнено 24 проверки, все с ожидаемым результатом: страница входа и Swagger UI открываются; описание API содержит 70 операций, у каждой есть краткое описание; анонимный запрос получает 401, вход без CSRF-токена — 403, неверный пароль — 401; секретарь суда планирует заседание — функция fn_plan_hearing создаёт заседание с двумя участниками, судья получает событие в открытом потоке SSE; судья регистрирует приговор с документом — функция fn_record_verdict создаёт архивную запись ARC-2026-000002, подписанную судьёй, и переводит дело в архив; в истории статусов появляются переходы на «завершено» и «в архив»; повторный приговор отклоняется (422); запрос методом, которого у адреса нет, получает 405; поиск по архиву находит два оправдательных дела — одно создано функцией в демонстрационных данных, другое — через API; заседание на время занятого судьи отклоняется ограничением EXCLUDE с сообщением «Судья уже занят в указанное время»."),
    L.p("На пустой базе прогонялся сценарий demo-flow.sh: 178 запросов по всем 70 операциям REST API, одно дело проведено от регистрации до архива, 45 намеренно ошибочных запросов получили ожидаемые коды от 400 до 422. Сценарий нашёл пропуск в доступе: список дел лица отдавался без проверки права читать дело. Пропуск закрыт, добавлен тест."),
    L.p("Отдельно проверен путь обновления для баз, созданных ранней версией проекта: повторный запуск миграций удаляет прежний триггер расписания и добавляет ограничения EXCLUDE, если их ещё нет; повторное выполнение changeset 0009 на базе с уже созданными ограничениями проходит без ошибок."),
];

const section7 = () => [
    L.h1("7 Инструкция по запуску"),
    L.p("Нужны JDK 21, Docker и подключение к PostgreSQL 16. База поднимается командой docker compose up -d (порт 5433, база, пользователь и пароль — presumption). Приложение собирается и запускается командой ./gradlew bootRun; схема создаётся миграциями при старте. Демонстрационные данные отчёта этапа 2 включаются профилем demo: ./gradlew bootRun --args='--spring.profiles.active=demo'; вход для сотрудников demo-сцены — логин из сценария (ivanov, petrov, sidorov, smirnova, kuznetsov, orlova, volkov, admin), пароль demo. Подключение к другой базе задаётся переменными окружения DB_URL, DB_USER и DB_PASSWORD; каталог файлов — APP_STORAGE_ROOT."),
    L.p("После запуска доступны страница входа http://localhost:8080/login.html, интерфейс Swagger http://localhost:8080/swagger-ui.html и описание API /v3/api-docs. Вход выполняется по логину и паролю, сессия действует для всех страниц и для Swagger UI; изменяющие запросы требуют CSRF-токен из cookie XSRF-TOKEN (заголовок X-XSRF-TOKEN). Для сервера helios собирается исполняемый JAR командой ./gradlew bootJar и запускается командой java -jar build/libs/presumption-0.0.1-SNAPSHOT.jar. Сценарий показа — docs/Демо-сценарий.md и docs/demo-flow.sh (178 шагов по всем операциям API). Тесты и сборка выполняются командой ./gradlew build; интеграционным тестам нужна работающая служба Docker. Диаграммы перерисовываются сценариями uml/gen_domain.py и uml/render.sh, сверка имён с кодом — uml/check_names.py."),
];

const section8 = () => [
    L.h1("8 Заключение"),
    L.p("На третьем этапе информационная система «Presumption» доведена от модели данных до работающего уровня бизнес-логики. База данных этапа 2 перенесена в девять миграций Liquibase с сохранением 26 таблиц, ограничений, триггеров, индексов и представления; уровень хранения построен на 29 сущностях JPA и 29 репозиториях Spring Data, дополнен файловым хранилищем и передачей сотрудника в соединение для триггеров аудита."),
    L.p("Главное ограничение этапа выполнено: все шесть функций и процедура PL/pgSQL этапа 2 вызываются приложением через native-запросы и аннотацию @Procedure, а для каждой таблицы определён единственный пишущий субъект — таблицы функций и триггеров в коде только читаются. Уровень бизнес-логики реализован четырнадцатью сервисами с правилами статусов, допусками доказательств, расписанием на ограничениях EXCLUDE и контролем доступа по ролям и по объектам; 70 операций REST описаны в Swagger, уведомления доставляются в реальном времени по «Приложению Б»."),
    L.p("Модель данных дополнена под четыре требования этапа 1 (FR-09, FR-11, FR-18, FR-20) и под «Приложение Б»; всё добавленное перечислено в разделе 2. Решения по вопросам, не определённым в отчётах, зафиксированы в разделе 2.4. Работа проверена 74 тестами на настоящем PostgreSQL и настоящими HTTP-запросами к собранному приложению: демо-режим и сценарий по всем 70 операциям REST API."),
    L.p("Дальнейшие шаги — четвёртый этап: страницы интерфейса в том же приложении, нагрузочный тест NFR-08 и итоговый отчёт."),
];

const sources = () => [
    L.h1("Список использованных источников"),
    ...[
        "[1] Отчет по первому этапу курсовой работы «Информационная система сопровождения уголовных дел и судебных процедур Presumption». 2026.",
        "[2] Отчет по второму этапу курсовой работы «Информационная система сопровождения уголовных дел и судебных процедур Presumption». 2026.",
        "[3] PostgreSQL Global Development Group. PostgreSQL Documentation: CREATE TABLE — Exclusion Constraints. URL: https://www.postgresql.org/docs/current/sql-createtable.html (дата обращения: 01.12.2026).",
        "[4] PostgreSQL Global Development Group. PostgreSQL Documentation: PL/pgSQL — SQL Procedural Language. URL: https://www.postgresql.org/docs/current/plpgsql.html (дата обращения: 01.12.2026).",
        "[5] PostgreSQL Global Development Group. PostgreSQL Documentation: LISTEN. URL: https://www.postgresql.org/docs/current/sql-listen.html (дата обращения: 01.12.2026).",
        "[6] Broadcom. Spring Boot Reference Documentation. URL: https://docs.spring.io/spring-boot/ (дата обращения: 01.12.2026).",
        "[7] Broadcom. Spring Data JPA Reference Documentation: query methods, native queries, stored procedures. URL: https://docs.spring.io/spring-data/jpa/reference/ (дата обращения: 01.12.2026).",
        "[8] Liquibase. Liquibase Documentation: changesets, contexts, runOnChange. URL: https://docs.liquibase.com/ (дата обращения: 01.12.2026).",
    ].map((text) => new Paragraph({
        indent: { left: 567, hanging: 567, firstLine: 0 },
        spacing: { line: 264, after: 40 },
        alignment: A.JUSTIFIED,
        children: [new TextRun({ text, font: L.FONT, size: L.SIZE })],
    })),
];

const appendix = () => [
    L.h1("Приложение А. Классы хранения со всеми полями"),
    L.p("В приложении те же три фрагмента модели хранения, что и на рисунках 3–5, но с полным перечнем полей каждого класса: первичный ключ подчёркнут, внешний ключ отмечен стрелкой на класс-цель, далее — остальные поля с типами Kotlin. Обозначения кратности — как в разделе 3.3. Рисунки приведены в масштабе, при котором все поля помещаются на страницу; файлы полного разрешения — uml/png/*-full.png в составе проекта."),
    // Первым — самый компактный фрагмент: он помещается на одной странице с заголовком приложения
    L.figure(png("domain-verdict-notifications-full.png"), 15.5),
    L.figureCaption("Рисунок А.1 — Классы хранения со всеми полями: приговор, архив, уведомления и аудит"),
    L.figure(png("domain-cases-full.png"), 18.5, true),
    L.figureCaption("Рисунок А.2 — Классы хранения со всеми полями: дела, лица, сроки и прокуроры"),
    L.figure(png("domain-evidence-hearings-full.png"), 19.4, true),
    L.figureCaption("Рисунок А.3 — Классы хранения со всеми полями: доказательства и заседания"),
];

module.exports = { section5, section6, section7, section8, sources, appendix };
