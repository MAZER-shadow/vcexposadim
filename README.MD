# Presumption

**Информационная система сопровождения уголовных дел и судебных процедур.**

Курсовая работа по дисциплине «Информационные системы». Университет ИТМО, факультет программной инженерии и компьютерной техники, группа P3310.

Выполняют: Полуянов Игорь Андреевич, Девятых Павел Леонидович.
Преподаватель: Карасёва Мария Александровна.

Этот файл — устройство проекта, инструкция по запуску, подробный план третьего этапа, описание четвёртого и журнал реализации.

## Состояние проекта

Этап 3 реализован: база данных этапа 2 перенесена в миграции Liquibase, построены уровень хранения и уровень бизнес-логики, REST API описан в Swagger. Диаграммы классов и отчёт готовы.

Этап 4 в работе: интерфейс готов — 12 страниц на чистом HTML, CSS и JavaScript, без сборки; данные и действия идут через REST API этапа 3. Проверка — 84 теста (72 интеграционных на настоящем PostgreSQL и 12 юнит-тестов), обход страниц в браузере по ролям, репетиция показа на свежей демонстрационной базе и демо-сценарий по всем 70 операциям API. Остались нагрузочный тест (NFR-08), резервное копирование (NFR-11), развёртывание (NFR-01), итоговый отчёт и презентация.

| Часть | Состояние |
|---|---|
| Миграции Liquibase: 26 таблиц отчёта этапа 2, 15 индексов, 14 триггеров, 6 функций и процедура этапа 2, ограничения EXCLUDE | готово |
| Уровень хранения: 29 JPA-сущностей, 29 репозиториев Spring Data, все 6 функций и процедура этапа 2 вызываются через native query и `@Procedure` | готово |
| Уровень бизнес-логики: 14 сервисов, правила статусов, доступ по ролям и по объектам | готово |
| Вход по логину и паролю, сессия, CSRF, смена ролей со следующего запроса | готово |
| REST API — 70 операций, у каждой описание для Swagger | готово |
| Swagger UI и описание API | <http://localhost:8080/swagger-ui.html> |
| Уведомления в реальном времени: `LISTEN / NOTIFY` и SSE («Приложение Б») | готово |
| Фоновые задачи: контроль сроков и срока хранения | готово |
| Интеграционные и юнит-тесты | 84 (72 и 12), все проходят |
| Демо-сценарий: наполнение базы и обход всех 70 операций API по ролям; порядок показа через страницы интерфейса | готовы: `docs/Демо-сценарий.md` (вручную в Swagger), `docs/demo-flow.sh` (скриптом), `docs/Демо-интерфейс.md` (интерфейс) |
| Диаграммы классов (фаза 4) | готовы: 6 рисунков из кода, `uml/` |
| Отчёт этапа 3 (фаза 5) | готов: `docs/Отчет_этап_3_Presumption.docx` и `.pdf` |
| Страницы интерфейса (этап 4): вход, рабочий стол, дела, лица, доказательства, прокуроры, заседания, архив и статистика, журнал, администрирование | готовы, проверены в браузере по ролям; порядок показа (`docs/Демо-интерфейс.md`) репетирован на свежей демонстрационной базе — раздел 9 |
| Нагрузочный тест (NFR-08), резервное копирование (NFR-11), развёртывание на helios (NFR-01) | не начаты |

## Содержание

- [1. О проекте](#1-о-проекте)
- [2. Архитектура](#2-архитектура)
- [3. Стек](#3-стек)
- [4. Структура проекта](#4-структура-проекта)
- [5. Запуск](#5-запуск)
- [6. План реализации этапа 3](#6-план-реализации-этапа-3)
  - [6.1. Что уже готово](#61-что-уже-готово)
  - [6.2. Фаза 1. Миграции Liquibase](#62-фаза-1-миграции-liquibase)
  - [6.3. Фаза 2. Уровень хранения](#63-фаза-2-уровень-хранения)
  - [6.4. Фаза 3. Уровень бизнес-логики](#64-фаза-3-уровень-бизнес-логики)
  - [6.5. Фаза 4. Диаграмма классов](#65-фаза-4-диаграмма-классов)
  - [6.6. Фаза 5. Отчёт](#66-фаза-5-отчёт)
- [7. Тестирование](#7-тестирование)
- [8. Соответствие требованиям](#8-соответствие-требованиям)
- [9. Этап 4. Уровень представления](#9-этап-4-уровень-представления)
- [10. Порядок работ и разделение](#10-порядок-работ-и-разделение)
- [11. Чек-лист этапа 3](#11-чек-лист-этапа-3)
- [12. Решения, отступления и добавки](#12-решения-отступления-и-добавки)
- [13. Журнал реализации](#13-журнал-реализации)

## 1. О проекте

«Presumption» предназначена для централизованного учёта и сопровождения уголовных дел, доказательств и судебных процедур. Система связывает дело, его участников, доказательства, судебные заседания и итоговый приговор; значимые операции фиксируются в журнале аудита, сроки и судебные мероприятия контролируются автоматически.

Ключевой принцип предметной области — **презумпция невиновности**: процессуальный статус лица («подозреваемый», «обвиняемый») хранится отдельно от итогового судебного решения, и наличие статуса не означает установленной виновности (FR-23).

### Этапы работы

| Этап | Содержание | Статус |
|---|---|---|
| 1 | Предметная область, назначение системы, требования FR-01 – FR-23 и NFR-01 – NFR-12, прецеденты UC-1 – UC-20, архитектура и технологии, «Приложение Б» (механизм уведомлений) | готов |
| 2 | ER-модель из 26 сущностей, даталогическая модель PostgreSQL, функции и процедуры PL/pgSQL, индексы | готов |
| 3 | **Диаграмма классов, уровень хранения, уровень бизнес-логики, отчёт** | готов |
| 4 | Уровень представления (страницы и REST API), итоговый отчёт, презентация | в работе: страницы готовы |

### Исходные документы

Этап 3 делается по отчётам. Имена таблиц, колонок, функций, триггеров и индексов берутся из них.

- **Отчёт этапа 1** — требования FR-01 – FR-23 и NFR-01 – NFR-12, прецеденты, сценарии UC-1 – UC-7, состав системы (раздел 5.1). В его конце — «Приложение Б» о реализации уведомлений (LISTEN/NOTIFY и SSE). Это раздел того же отчёта, а не отдельное приложение: система остаётся одним монолитом.
- **Отчёт этапа 2** — состав сущностей (раздел 3.1), отношения (4.1), обеспечение целостности (6), функции и процедуры (8), индексы (9), сценарии проверки (10).
- **Пакет SQL этапа 2** — `00_create_database.sql`, `01_schema.sql`, `02_seed.sql`, `03_drop_database.sql`.

### Что требуется на этапе 3

1. Диаграмма классов, представляющая общую архитектуру системы.
2. Уровень хранения информации на основе базы данных этапа 2.
3. Функции и процедуры PL/pgSQL этапа 2 **обязательно используются** и не заменяются аналогичными запросами на уровне хранения.
4. Уровень бизнес-логики по бизнес-процессам этапа 1.
5. Отчёт.

Пункт 3 — главное ограничение. Всё, для чего на этапе 2 есть функция, вызывается только через неё. Это зафиксировано в двух таблицах: [кто чем пишет](#шаг-3-кто-чем-пишет) и [функции этапа 2 и их вызов](#шаг-4-функции-этапа-2-и-их-вызов).

## 2. Архитектура

Приложение — монолит: один исполняемый JAR Spring Boot со встроенным Tomcat. В нём живут и серверная часть, и клиентская.

```text
                     Браузер: HTML + CSS + JavaScript
        статика: /  /css/…  /js/…      данные: /api/…      поток: /api/notifications/stream
   └──────────────────────┬─────────────────────────┴──────────────────────────────┘
                          ▼
┌────────────────────────── Spring Boot (один JAR) ───────────────────────────┐
│                                                                             │
│   static/        страницы и скрипты интерфейса            клиентский слой   │
│   controller     REST API                                  HTTP и доступ    │
│   security       вход, сессия, роли                        HTTP и доступ    │
│   service        бизнес-правила, транзакции, полномочия    бизнес-логика    │
│   repository     Spring Data JPA                           доступ к данным  │
│   dbfn           вызов pl/pgsql-функций этапа 2            доступ к данным  │
│   storage        файлы доказательств и документов         файлы             │
│   db/changelog   миграции Liquibase                        хранение          │
│                                                                             │
└───────────────┬────────────────────────────────────────┬────────────────────┘
                ▼                                        ▼
       PostgreSQL (база presumption)             каталог app.storage.root
       26 таблиц, триггеры, fn_*, pr_*            скан-копии и документы
```

### Соответствие слоям отчёта этапа 1

| Слой (отчёт этапа 1, раздел 5.1) | Где в проекте | Когда |
|---|---|---|
| Клиентский: HTML, CSS, JavaScript | `src/main/resources/static/` | этап 4 |
| HTTP и доступ: Spring MVC, Spring Security | `controller/`, `security/`, `config/SecurityConfig` | этап 3 (security), этап 4 (controller) |
| Бизнес-логика: Kotlin, Spring Boot, Bean Validation, транзакции | `service/`, `service/policy/`, `dto/` | этап 3 |
| Доступ к данным: Spring Data JPA, Hibernate | `repository/`, `domain/entity/` | этап 3 |
| Доступ к данным: функции и процедуры PL/pgSQL этапа 2 | `dbfn/` | этап 3 |
| Хранение: PostgreSQL | `src/main/resources/db/changelog/` | этап 3 |
| Файлы: файловое хранилище сервера | `storage/` | этап 3 |
| Сборка и развёртывание: executable JAR, встроенный Tomcat | `build.gradle.kts`, `./gradlew bootJar` | готово |

В отчёте этапа 1 указан Maven. Здесь Gradle (Kotlin DSL): на архитектуру это не влияет, уточнение описано в отчёте этапа 3 (раздел 2.1).

### Правила зависимостей

- Вызов идёт только сверху вниз: `controller → service → repository`, `dbfn`, `storage`. Слой ничего не знает о тех, кто его вызывает.
- SQL есть только в `repository` и `dbfn`. В `service` и `controller` его нет (NFR-02).
- Весь доступ к данным идёт через Spring Data JPA — обычные запросы и native query. Отдельного JDBC-слоя нет.
- Между слоями передаются только классы из `dto`. Сущности из `domain/entity` не покидают `service` и `repository`.
- `domain` не зависит от Spring и от других пакетов приложения.

### Почему фронтенд живёт внутри приложения

Так предложено в отчёте этапа 1: интерфейс — статические страницы, JavaScript обращается к REST API серверной части, приложение запускается на helios как один JAR. Из этого следует:

- один процесс, один порт (8080), одна сборка — на helios не нужны ни веб-сервер, ни Node.js;
- нет отдельной сборки фронтенда и настроек CORS: страницы и API имеют один источник;
- сессия и CSRF работают обычным образом, потому что браузер общается только с одним сервером.

## 3. Стек

| Технология | Версия | Зачем |
|---|---|---|
| Kotlin | 2.3.21 | язык серверной части |
| Spring Boot | 4.1.3 | каркас приложения, автоматическая настройка |
| Spring MVC | из Boot | REST API и раздача статических страниц |
| Spring Security | из Boot | вход, сессия, роли (подключается в фазе 3) |
| Spring Data JPA + Hibernate | из Boot | доступ к данным: репозитории и native query к функциям этапа 2 |
| Bean Validation | из Boot | проверка команд |
| PostgreSQL | 16 | СУБД |
| Liquibase | из Boot | миграции схемы |
| Gradle (Kotlin DSL) | 9.7.1 | сборка |
| JDK | 21 | платформа |
| JUnit, Testcontainers | из Boot | тесты |
| PlantUML | любая | диаграммы (раздел 6.5) |

Версии библиотек Kotlin, Spring Security, Liquibase, Testcontainers и драйвера PostgreSQL берутся из BOM Spring Boot. В `build.gradle.kts` явно указаны только версии Spring Boot и плагина Kotlin; версия плагина должна совпадать с версией Kotlin в BOM.

## 4. Структура проекта

```text
.
├─ build.gradle.kts                 сборка: плагины и зависимости
├─ settings.gradle.kts              имя проекта — presumption
├─ docker-compose.yml               PostgreSQL для локальной разработки
├─ README.MD                        этот файл
├─ uml/                             диаграммы классов: *.puml, сценарии gen_domain.py / check_names.py / render.sh, png/ и svg/
├─ docs/                            отчёт этапа 3: Отчет_этап_3_Presumption.docx и .pdf; src/ — сборка отчёта;
│                                   Демо-сценарий.md и demo-flow.sh — показ системы по ролям через REST;
│                                   Демо-интерфейс.md — показ системы через страницы интерфейса
│
├─ src/main/kotlin/ru/se/ifmo/presumption/
│  ├─ PresumptionApplication.kt     точка входа
│  ├─ config/                       SecurityConfig; ActorAwareDataSource (проброс актёра); настройки; OpenAPI
│  ├─ security/                     сотрудник в контексте безопасности, сессия, CSRF, JSON-ответы об отказе
│  ├─ bootstrap/                    начальный администратор; пароли демо-учётных записей
│  ├─ controller/                   REST API /api и поток SSE — 13 контроллеров в 7 файлах, 70 операций
│  ├─ service/                      бизнес-логика: 14 сервисов и 3 маппера представлений
│  │  └─ policy/                    правила без БД: переходы статусов, доступ к делам
│  ├─ repository/                   Spring Data JPA — 29 репозиториев
│  ├─ dbfn/                         вызов 6 функций и процедуры этапа 2 (5 интерфейсов), сигнал pg_notify, перевод ошибок СУБД
│  ├─ domain/
│  │  ├─ entity/                    JPA-сущности: 26 таблиц отчёта и добавленные
│  │  └─ enums/                     коды ролей и статусов, конвертеры JPA
│  ├─ dto/                          запросы и ответы REST API с описанием для Swagger
│  ├─ exception/                    доменные исключения, аспект перевода ошибок, JSON-обработчик
│  ├─ storage/                      файловое хранилище
│  ├─ job/                          фоновые задачи
│  └─ realtime/                     слушатель LISTEN и реестр SSE-соединений
│
├─ src/main/resources/
│  ├─ application.yml               настройки
│  ├─ application-demo.yml          демо-режим
│  ├─ db/changelog/                 миграции Liquibase: мастер-yaml и 9 SQL-файлов
│  └─ static/                       интерфейс этапа 4: 12 страниц *.html, css/style.css, js/ (6 общих модулей и pages/ — по файлу на страницу)
│
└─ src/test/kotlin/ru/se/ifmo/presumption/
   ├─ integration/                  13 классов сценарных тестов на настоящем PostgreSQL
   ├─ unit/                         правила статусов и источник данных с актёром — без базы
   └─ support/                      контейнер, аннотация @IntegrationTest, @WithEmployee, тестовые сотрудники
```

В каждом пакете лежит `package-info.kt` с описанием, что в нём находится.

### Назначение пакетов

| Пакет | Слой | Что там |
|---|---|---|
| `config` | HTTP и доступ | `SecurityConfig`, `ActorAwareDataSource` с `ActorDataSourceConfig`, `AppProperties`, `ApplicationConfig` |
| `security` | HTTP и доступ | `EmployeePrincipal`, `CurrentEmployee`, `EmployeeUserDetailsService`, `EmployeeSessionContextRepository`, `RestResponses`, `CsrfCookieFilter` |
| `bootstrap` | — | `AdminBootstrap`, `DemoAccountInitializer` |
| `controller` | HTTP и доступ | `AuthController`, `AccountController` (учётные записи и справочники), `CaseController` (дела, лица, сроки), `EvidenceController` (доказательства и прокуроры), `HearingController`, `VerdictController` (приговор, архив, статистика), `NotificationController` (уведомления, SSE, аудит) |
| `service` | бизнес-логика | `AuthService`, `AccountService`, `DictionaryService`, `CaseService`, `PersonService`, `DeadlineService`, `EvidenceService`, `ProsecutorService`, `HearingService`, `VerdictService`, `ArchiveService`, `StatisticsService`, `NotificationService`, `AuditService`; мапперы `CaseMapper`, `EvidenceMapper`, `HearingMapper` |
| `service.policy` | бизнес-логика | `CaseStatusPolicy`, `HearingStatusPolicy`, `CaseAccessPolicy` |
| `repository` | доступ к данным | Spring Data JPA репозитории; четыре таблицы функций и триггеров — только чтение |
| `dbfn` | доступ к данным | `ProsecutorFunctionRepository`, `EvidenceFunctionRepository`, `ArchiveFunctionRepository`, `DeadlineProcedureRepository`, `NotificationSignalRepository`, `DbErrorTranslator` |
| `domain` | — | модель предметной области |
| `domain.entity` | доступ к данным | JPA-сущности: 26 таблиц отчёта этапа 2 и добавленные |
| `domain.enums` | — | коды ролей и статусов, конвертеры JPA |
| `dto` | — | `…Request` на входе, `…View`, `…Response` на выходе |
| `exception` | — | доменные исключения, `DbErrorTranslationAspect`, `ApiExceptionHandler` |
| `storage` | файлы | `FileStorageService` |
| `job` | бизнес-логика | `SystemJobs`: контроль сроков и срока хранения |
| `realtime` | HTTP и доступ | `NotificationListener` (LISTEN), `SseEmitterRegistry` |

## 5. Запуск

### Требования

- JDK 21.
- Docker (для PostgreSQL и для интеграционных тестов). Если Docker запущен через colima, настраивать ничего не нужно: скрипт сборки сам находит его сокет.

### Локальный запуск

```bash
docker compose up -d      # PostgreSQL на localhost:5433, база presumption
./gradlew bootRun         # приложение на http://localhost:8080
```

Первый запуск `./gradlew` скачивает Gradle 9.7.1 и зависимости — это несколько минут.

При первом старте на пустой базе создаётся администратор `admin` с паролем `admin` — смените пароль (переменная `APP_ADMIN_PASSWORD` или `POST /api/auth/password`).

Что открыть:

- <http://localhost:8080/swagger-ui.html> — Swagger UI: все операции API с описанием.
- <http://localhost:8080/v3/api-docs> — описание API в JSON (OpenAPI).
- <http://localhost:8080/> — интерфейс системы: без входа открывается страница входа, после входа — рабочий стол (раздел 9).
- <http://localhost:8080/login.html> — страница входа; после входа сессия действует и для Swagger UI.
- <http://localhost:8080/actuator/health> — `{"status":"UP"}`.

Как работать в Swagger UI:

1. Откройте `login.html`, войдите (в демо-режиме — `orlova` / `demo` или любая другая демо-учётная запись).
2. Вернитесь на `swagger-ui.html`: запросы «Try it out» идут уже от вошедшего сотрудника, CSRF-токен подставляется автоматически.
3. Без входа защищённые операции возвращают 401 с понятным сообщением.

Готовый порядок показа — `docs/Демо-сценарий.md`: 178 шагов по ролям с телами запросов и ожидаемыми ответами (одно дело от регистрации до архива, отказы по ролям и правилам). Тот же сценарий одной командой — `bash docs/demo-flow.sh`; нужно запущенное приложение на **пустой** базе, иначе шаги создания вернут 409. Скрипт печатает по строке на шаг и итог `ИТОГО: успешно 178, ошибок 0`.

Показ через страницы интерфейса на демонстрационных учётных записях — `docs/Демо-интерфейс.md`: девять шагов от рабочего стола следователя до журнала администратора, с отказами по ролям и правилам.

Демонстрационный режим — накатывает сцену из `02_seed.sql` этапа 2 (три дела, восемь сотрудников по ролям, заседания, приговор и архив) и ставит всем демо-учётным записям пароль `demo`:

```bash
docker compose down -v                                             # только если база уже создавалась без демо-данных
./gradlew bootRun --args='--spring.profiles.active=demo'
```

Демо-учётные записи: `ivanov` (следователь), `petrov` и `sidorov` (прокуроры), `smirnova` (руководитель прокуратуры), `kuznetsov` (судья), `orlova` (секретарь суда), `volkov` (сотрудник хранения), `admin`.

Останов:

- приложение — `Ctrl+C` в терминале;
- база — `docker compose stop`;
- база вместе с данными — `docker compose down -v`. Так стартуют с чистого листа, когда нужно накатить миграции заново.

Порт 5433 выбран потому, что 5432 на машине разработки занят базой из другой лабораторной работы.

### Команды

| Команда | Что делает |
|---|---|
| `./gradlew bootRun` | запускает приложение |
| `./gradlew build` | собирает и запускает тесты |
| `./gradlew test` | запускает только тесты; нужен запущенный Docker; отчёт в `build/reports/tests/test/index.html` |
| `./gradlew bootJar` | собирает `build/libs/presumption-0.0.1-SNAPSHOT.jar` |
| `./gradlew compileKotlin` | быстро проверяет, что код компилируется |

Подключиться к базе: `docker exec -it presumption-db psql -U presumption -d presumption`.

### Настройки

| Переменная окружения | Свойство | По умолчанию |
|---|---|---|
| `DB_URL` | `spring.datasource.url` | `jdbc:postgresql://localhost:5433/presumption` |
| `DB_USER` | `spring.datasource.username` | `presumption` |
| `DB_PASSWORD` | `spring.datasource.password` | `presumption` |
| `APP_STORAGE_ROOT` | `app.storage.root` | `./storage` |
| `APP_ADMIN_LOGIN` | `app.admin.login` | `admin` |
| `APP_ADMIN_PASSWORD` | `app.admin.password` | `admin` |
| `APP_DEMO_PASSWORD` | `app.demo.password` | `demo` |

Остальные настройки — в `src/main/resources/application.yml`.

### На сервере helios

```bash
./gradlew bootJar
# скопировать build/libs/presumption-0.0.1-SNAPSHOT.jar на сервер, затем:
DB_URL=jdbc:postgresql://<хост>:5432/<база> DB_USER=<пользователь> DB_PASSWORD=<пароль> \
APP_STORAGE_ROOT=/<путь>/storage java -jar presumption-0.0.1-SNAPSHOT.jar
```

Миграции применяются при старте: отдельного шага настройки базы нет (NFR-01, NFR-10).

### IntelliJ IDEA

1. Открыть папку проекта как проект Gradle.
2. В Settings → Build, Execution, Deployment → Build Tools → Gradle выбрать JDK 21.

## 6. План реализации этапа 3

Пять фаз. Фаза 1 общая, после неё работа делится на две независимые части (раздел 10).

### 6.1. Что уже готово

Все пять фаз выполнены; разделы 6.2–6.4 остаются как описание того, как устроены слои.

| Фаза | Состояние | Проверка |
|---|---|---|
| 1. Миграции Liquibase | готово: 9 SQL-файлов, при старте создаётся вся схема этапа 2 | `ApplicationIT`: 29 таблиц, 6 функций, процедура, 14 триггеров, 15 индексов отчёта, ограничения EXCLUDE, представление |
| 2. Уровень хранения | готово: сущности сверяются со схемой при старте (`ddl-auto: validate`), функции этапа 2 вызываются через native query | сценарные тесты, в том числе прямым SQL мимо приложения |
| 3. Уровень бизнес-логики | готово: 14 сервисов, политики, доступ по ролям и по объектам | 13 классов сценариев |
| 4. Диаграмма классов | готово: 6 рисунков, имена сверены с кодом | `uml/check_names.py` |
| 5. Отчёт | готов: 36 страниц, DOCX и PDF | `docs/src/build.sh`, проверка оформления 9/9 |

О том, что при реализации пришлось уточнить по сравнению с планом, — раздел 13.

### 6.2. Фаза 1. Миграции Liquibase

**Цель:** приложение при старте само создаёт схему этапа 2 — таблицы, ограничения, триггеры, функции, процедуру, индексы — а с контекстом `demo` ещё и демонстрационные данные.

#### Файлы

Все лежат в `src/main/resources/db/changelog/`.

| Файл | Changeset | Что внутри |
|---|---|---|
| `db.changelog-master.yaml` | — | список changeset |
| `001-schema.sql` | `0001-schema` | расширение `btree_gist`, 26 таблиц, последовательность `archive_number_seq`, ограничения PK, FK, UNIQUE, CHECK, EXCLUDE |
| `002-indexes.sql` | `0002-indexes` | индексы из раздела 9 отчёта этапа 2 |
| `003-functions.sql` | `0003-functions`, `runOnChange: true` | 14 триггеров с функциями, шесть прикладных функций и процедура; снимает прежний триггер расписания |
| `004-views.sql` | `0004-views`, `runOnChange: true` | представление `v_person_case_status` |
| `005-dictionaries.sql` | `0005-dictionaries` | роли, статусы дела, процессуальные роли, типы доказательств, категории дел, подразделения, залы |
| `006-user-notifications.sql` | `0006-user-notifications` | `user_notification` и `hearing_history` из «Приложения Б» отчёта этапа 1 |
| `007-demo-data.sql` | `007-demo-data`, `context: demo` | демонстрационные данные из `02_seed.sql` этапа 2 |
| `008-extensions.sql` | `0008-extensions` | расширения под FR-09, FR-11 и FR-18: основание допуска, утеря доказательства, уведомления о хранении, документы заседания |
| `009-hearing-schedule.sql` | `0009-hearing-schedule`, без разбиения | ограничения расписания `EXCLUDE` для баз, созданных без них |

#### Мастер-ченджлог

Стиль прежний: обычный SQL в файлах рядом с yaml, один файл — один changeset.

```yaml
databaseChangeLog:
  - logicalFilePath: db/changelog/db.changelog-master.yaml

  - changeSet:
      id: 0001-schema
      author: pavel
      changes:
        - sqlFile:
            path: 001-schema.sql
            relativeToChangelogFile: true

  - changeSet:
      id: 0002-indexes
      author: pavel
      changes:
        - sqlFile:
            path: 002-indexes.sql
            relativeToChangelogFile: true

  # Файл переигрывается целиком при каждом изменении. Внутри тел $$ … $$ есть «;»,
  # поэтому разбиение на команды выключено; комментарии не вырезаются.
  - changeSet:
      id: 0003-functions
      author: pavel
      runOnChange: true
      changes:
        - sqlFile:
            path: 003-functions.sql
            relativeToChangelogFile: true
            splitStatements: false
            stripComments: false

  - changeSet:
      id: 0004-views
      author: pavel
      runOnChange: true
      changes:
        - sqlFile:
            path: 004-views.sql
            relativeToChangelogFile: true

  - changeSet:
      id: 0005-dictionaries
      author: igor
      changes:
        - sqlFile:
            path: 005-dictionaries.sql
            relativeToChangelogFile: true

  - changeSet:
      id: 0006-user-notifications
      author: igor
      changes:
        - sqlFile:
            path: 006-user-notifications.sql
            relativeToChangelogFile: true

  # Выполняется, только если приложение запущено с контекстом demo
  - changeSet:
      id: 0007-demo-data
      author: igor
      context: demo
      changes:
        - sqlFile:
            path: 007-demo-data.sql
            relativeToChangelogFile: true

  - changeSet:
      id: 0008-extensions
      author: igor
      changes:
        - sqlFile:
            path: 008-extensions.sql
            relativeToChangelogFile: true
```

#### Правила переноса

1. `00_create_database.sql` и `03_drop_database.sql` этапа 2 — команды psql, в миграции они не попадают. Базу создаёт `docker-compose.yml`, пересоздаёт `docker compose down -v`.
2. Команды psql (начинаются с `\`) в SQL-файлы не переносятся: JDBC их не выполняет.
3. Триггеры создаются через `CREATE OR REPLACE TRIGGER` (есть с PostgreSQL 14). Тогда файл `003-functions.sql` можно выполнять повторно.
4. Всё, что помечено `runOnChange: true`, состоит только из `CREATE OR REPLACE`.
5. Справочники отделены от демонстрационных данных: справочники нужны приложению всегда, демо-данные — только с контекстом `demo`.
6. Расширения PostgreSQL не используются (отчёт этапа 2, раздел 5).
7. Демонстрационные хеши паролей — заглушки (отчёт этапа 2, раздел 5). Настоящие BCrypt-хеши при старте проставляет `DemoAccountInitializer` в профиле `demo`.
8. Если в демонстрационных данных выполняются операции, попадающие в аудит, актёр задаётся командой `set_config('app.employee_id', '<id>', true)`. Третий аргумент `true` — настройка действует до конца транзакции и не остаётся в соединении.
9. Демонстрационные операции, для которых есть функции этапа 2, выполняются этими функциями: назначение прокуроров — `fn_assign_prosecutor`, передача доказательства — `fn_transfer_evidence`, напоминания по срокам — `pr_generate_deadline_notifications`.

#### Сверка с отчётом этапа 2

Перед тем как считать фазу готовой:

- [x] 26 таблиц по списку раздела 3.1.
- [x] Составные первичные ключи у `employee_roles`, `case_persons`, `prosecutor_categories`, `hearing_participants` (раздел 4).
- [x] `prosecutor_profiles.employee_id` — связь 1:0..1 с `employees`; `archive_records.case_id` — UNIQUE (раздел 4.1).
- [x] Триггеры по разделу 6, имена из раздела 10: `fn_check_case_status`, `protect_transfer_history`; расписание — ограничения `EXCLUDE USING gist` (разделы 5 и 6).
- [x] Шесть функций и одна процедура по разделу 8; сигнатуры совпадают с примерами вызова.
- [x] 15 индексов раздела 9 с теми же именами.
- [x] Представление `v_person_case_status` (раздел 4): процессуальная роль и результат приговора рядом, отдельного поля виновности нет.
- [x] Демонстрационные данные: два дела в работе, одно завершено и архивировано с оправдательным приговором (раздел 7).
- [x] Базовые объекты совпадают с отчётом; добавленное — только из раздела «Расширения под требования этапа 1» и из «Приложения Б».

#### Состав `003-functions.sql`

| Объект | Тип | Что делает (отчёт этапа 2, раздел 6) |
|---|---|---|
| `fn_check_case_status()` | функция-триггер на `criminal_cases` | проверяет допустимую последовательность переходов; требует итоговый приговор перед завершением дела |
| триггер истории статусов | функция-триггер на `criminal_cases` | автоматически добавляет старый и новый статус в `case_status_history` |
| триггеры передачи доказательства | функции-триггеры на `evidence_transfers` и `evidences` | проверяют текущего держателя, обновляют место хранения; триггер `protect_transfer_history` запрещает редактировать и удалять прежние записи |
| триггеры приговора и архива | функции-триггеры на `verdicts`, `archive_records` | проверяют роль судьи, дату приговора, соответствие архивной записи делу |
| триггеры аудита | функция-триггер на основных таблицах | сохраняют INSERT, UPDATE и DELETE в `audit_log` |
| триггер защиты аудита | триггер на `audit_log` | запрещает изменять и удалять записи журнала (NFR-12) |
| `fn_recommend_prosecutor` | функция | доступные прокуроры с нагрузкой и совпадением специализации |
| `fn_assign_prosecutor` | функция | назначение с проверками |
| `fn_transfer_evidence` | функция | запись о передаче доказательства |
| `fn_plan_hearing` | функция | заседание, участники из лиц дела, уведомления лицам; расписание защищают ограничения `EXCLUDE` |
| `fn_record_verdict` | функция | приговор, завершение дела, архивная запись, перевод дела в архив |
| `fn_search_archive` | функция | поиск по архиву; дополнена фильтром по сроку наказания (FR-20, см. «Расширения под требования этапа 1») |
| `pr_generate_deadline_notifications` | процедура | отмечает просроченные сроки и создаёт уведомления |

#### Ограничения судебного расписания

Отчёт этапа 2 (разделы 5 и 6) защищает расписание ограничениями `EXCLUDE USING gist` на расширении `btree_gist`. Они перенесены как есть — в `001-schema.sql` вместе с таблицей `hearings`:

```sql
CREATE EXTENSION IF NOT EXISTS btree_gist;

CREATE TABLE hearings (
    …
    CONSTRAINT ex_hearing_room_time EXCLUDE USING gist
        (courtroom_id WITH =, tstzrange(starts_at, ends_at, '[)') WITH &&)
        WHERE (status <> 'cancelled'),
    CONSTRAINT ex_hearing_judge_time EXCLUDE USING gist
        (judge_id WITH =, tstzrange(starts_at, ends_at, '[)') WITH &&)
        WHERE (status <> 'cancelled')
);
```

Полуоткрытый интервал `[начало; окончание)`: следующее заседание можно назначить ровно в момент окончания предыдущего. Отменённое заседание слот освобождает.

В отличие от триггера, ограничение `EXCLUDE` видит и незафиксированные строки другой транзакции: параллельная вставка ждёт фиксации первой и затем отклоняется. Поэтому блокировки в сервисе не нужны. Нарушение ограничения приходит с SQLSTATE `23P01`; `DbErrorTranslator` распознаёт имя ограничения и возвращает «Судья уже занят в указанное время» или «Зал уже занят в указанное время». Проверено тестом `HearingIT.twoParallelHearingsForTheSameJudgeGiveOneSuccessAndOneConflict`.

Для баз, созданных ранней версией проекта — с триггером `fn_check_hearing` вместо ограничений, — `003-functions.sql` снимает триггер и функцию (`DROP … IF EXISTS`), а changeset `0009-hearing-schedule` добавляет ограничения, если их ещё нет. Путь обновления проверен на копии такой базы.

#### Процедура уведомлений по срокам

FR-06 требует два предупреждения: за 3 дня до срока и в день просрочки. Отчёт этапа 2 требует не отправлять повторно по тому же сроку. Оба условия выполнены, если у каждого из двух предупреждений свой «один раз».

```sql
CREATE OR REPLACE PROCEDURE pr_generate_deadline_notifications(p_as_of timestamptz DEFAULT now())
LANGUAGE plpgsql AS $$
BEGIN
    -- Просроченные сроки меняют статус
    UPDATE case_deadlines
       SET status = 'overdue'
     WHERE status = 'open' AND due_at < p_as_of;

    -- Напоминание: срок наступает в течение 3 дней. Один раз на пару (срок, следователь)
    INSERT INTO notifications (deadline_id, recipient_employee_id, subject, body, channel)
    SELECT d.deadline_id, c.investigator_id,
           'Приближается процессуальный срок',
           d.description || '. Срок: ' || to_char(d.due_at, 'DD.MM.YYYY HH24:MI'),
           'in_app'
      FROM case_deadlines d
      JOIN criminal_cases c ON c.case_id = d.case_id
     WHERE d.status = 'open'
       AND d.due_at <= p_as_of + interval '3 days'
       AND NOT EXISTS (
            SELECT 1 FROM notifications n
             WHERE n.deadline_id = d.deadline_id
               AND n.recipient_employee_id = c.investigator_id
               AND n.subject = 'Приближается процессуальный срок');

    -- Нарушение срока: создаётся на первом запуске после истечения срока, то есть в день просрочки.
    -- Один раз на пару (срок, следователь)
    INSERT INTO notifications (deadline_id, recipient_employee_id, subject, body, channel)
    SELECT d.deadline_id, c.investigator_id,
           'Нарушен процессуальный срок',
           d.description || '. Срок: ' || to_char(d.due_at, 'DD.MM.YYYY HH24:MI'),
           'in_app'
      FROM case_deadlines d
      JOIN criminal_cases c ON c.case_id = d.case_id
     WHERE d.status = 'overdue'
       AND NOT EXISTS (
            SELECT 1 FROM notifications n
             WHERE n.deadline_id = d.deadline_id
               AND n.recipient_employee_id = c.investigator_id
               AND n.subject = 'Нарушен процессуальный срок');
END;
$$;
```

#### Уведомления из «Приложения Б»

«Приложение Б» отчёта этапа 1 добавляет таблицу `user_notification` и историю изменений заседаний. Имена внешних ключей в нём помечены как предварительные, поэтому здесь они согласованы с моделью этапа 2: `employees(employee_id)`, `hearings(hearing_id)`.

```sql
CREATE TABLE hearing_history (
    hearing_history_id bigint GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    hearing_id         bigint NOT NULL REFERENCES hearings(hearing_id),
    event_type         varchar(32) NOT NULL CHECK (event_type IN
                           ('HEARING_CREATED', 'HEARING_RESCHEDULED', 'HEARING_CANCELLED')),
    changed_by         bigint REFERENCES employees(employee_id) ON DELETE SET NULL,
    changed_at         timestamptz NOT NULL DEFAULT now()
);

-- Постоянное хранилище уведомлений. Сигнал pg_notify передаёт только идентификатор записи,
-- поэтому потеря сигнала не означает потери уведомления.
CREATE TABLE user_notification (
    id                    bigint GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    recipient_employee_id bigint NOT NULL REFERENCES employees(employee_id) ON DELETE CASCADE,
    hearing_id            bigint NOT NULL REFERENCES hearings(hearing_id),
    hearing_history_id    bigint NOT NULL REFERENCES hearing_history(hearing_history_id),
    event_type            varchar(32) NOT NULL,
    message               text NOT NULL,
    created_at            timestamptz NOT NULL DEFAULT now(),
    read_at               timestamptz,
    -- Одна и та же смена заседания не создаёт адресату два уведомления
    UNIQUE (recipient_employee_id, hearing_history_id)
);

-- Быстрый вывод непрочитанных
CREATE INDEX ix_notification_unread
    ON user_notification (recipient_employee_id, created_at DESC)
 WHERE read_at IS NULL;

-- Ответ участника о явке хранится отдельно от прочтения уведомления («Приложение Б», Б.5)
ALTER TABLE hearing_participants
    ADD COLUMN response_at timestamptz,
    ADD COLUMN updated_by bigint REFERENCES employees(employee_id) ON DELETE SET NULL;
```

Таблица `hearing_attendance` из «Приложения Б» в отчёте дана как пример. Модель этапа 2 уже хранит статус явки в `hearing_participants`, поэтому сюда добавлены только две недостающие колонки: время ответа и кто его внёс.

#### Расширения под требования этапа 1

Четыре требования этапа 1 в модели этапа 2 нечем реализовать: FR-09, FR-11, FR-18 и FR-20. Чтобы их сделать, модель дополняется. Базовые 26 таблиц и объекты отчёта этапа 2 остаются прежними; всё добавленное перечисляется в отчёте этапа 3 в разделе «Уточнения».

| FR | Чего не хватает в модели этапа 2 | Что добавляется |
|---|---|---|
| FR-09 | где хранить основание смены допуска | колонка `evidences.admissibility_reason` |
| FR-11 | как зафиксировать утерю и к чему привязать уведомление о хранении | колонки утери в `evidences`; колонка `notifications.evidence_id` |
| FR-18 | где хранить документы заседания | таблица `hearing_documents` |
| FR-20 | функция поиска не принимает срок наказания | два необязательных параметра у `fn_search_archive` |

**FR-09. Основание допуска.** В требовании сказано: «прежний статус и основание изменения сохраняются в аудите». Триггер аудита этапа 2 записывает строку до и после изменения. Значит, достаточно, чтобы основание было колонкой той же строки: старый статус со старым основанием попадёт в `old_data`, новый — в `new_data`. Отдельная таблица истории не нужна.

**FR-11. Утеря и срок хранения.** Утеря фиксируется тремя колонками в `evidences`: когда, что написано и кто зарегистрировал. Уведомление о сроке хранения нужно отправить один раз, поэтому оно связывается с доказательством колонкой `notifications.evidence_id` — так же, как уведомление о заседании связано с `hearing_id`.

**FR-18. Документы заседания.** Таблица `hearing_documents` повторяет состав `evidence_files`: в базе метаданные и ссылка, сам файл — в хранилище.

**FR-20. Срок наказания в поиске.** Функция этапа 2 дополнена двумя необязательными параметрами — минимальный и максимальный срок — и колонкой `imprisonment_months` в результате. Вызов с четырьмя аргументами, как в примерах отчёта этапа 2, работает по-прежнему. Так весь поиск остаётся внутри функции. Вариант «отфильтровать строки в сервисе» не используется: для него нужен второй запрос к таблицам в обход функции.

Файл `008-extensions.sql`:

```sql
-- FR-09: основание текущего статуса допуска
ALTER TABLE evidences
    ADD COLUMN admissibility_reason text;

-- FR-11: регистрация утери доказательства
ALTER TABLE evidences
    ADD COLUMN lost_at            timestamptz,
    ADD COLUMN loss_note          text,
    ADD COLUMN loss_registered_by bigint REFERENCES employees(employee_id) ON DELETE SET NULL;

-- FR-11: уведомление о сроке хранения привязано к доказательству, чтобы отправить его один раз
ALTER TABLE notifications
    ADD COLUMN evidence_id bigint REFERENCES evidences(evidence_id) ON DELETE CASCADE;

CREATE INDEX idx_notifications_evidence
    ON notifications (evidence_id, recipient_employee_id)
 WHERE evidence_id IS NOT NULL;

-- FR-18: документы заседания — по образцу evidence_files
CREATE TABLE hearing_documents (
    hearing_document_id bigint GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    hearing_id          bigint NOT NULL REFERENCES hearings(hearing_id) ON DELETE CASCADE,
    original_name       varchar(255) NOT NULL,
    storage_path        varchar(500) NOT NULL UNIQUE,
    mime_type           varchar(120) NOT NULL,
    size_bytes          bigint NOT NULL CHECK (size_bytes > 0),
    checksum_sha256     char(64),
    uploaded_by         bigint NOT NULL REFERENCES employees(employee_id) ON DELETE RESTRICT,
    uploaded_at         timestamptz NOT NULL DEFAULT now()
);
```

Функция `fn_search_archive` в файле `003-functions.sql`:

```sql
-- Прежний вариант с четырьмя параметрами удаляется: у новой версии другой состав результата,
-- а заменить функцию с иным типом результата через CREATE OR REPLACE нельзя.
DROP FUNCTION IF EXISTS fn_search_archive(varchar, bigint, varchar, integer);

CREATE OR REPLACE FUNCTION fn_search_archive(
    p_article_code varchar DEFAULT NULL,
    p_judge_id     bigint DEFAULT NULL,
    p_outcome      varchar DEFAULT NULL,
    p_year         integer DEFAULT NULL,
    p_min_months   integer DEFAULT NULL,   -- FR-20
    p_max_months   integer DEFAULT NULL    -- FR-20
)
RETURNS TABLE (
    archive_number      varchar,
    case_number         varchar,
    article_code        varchar,
    verdict_date        date,
    outcome             varchar,
    imprisonment_months integer,   -- FR-20
    judge_name          text
)
LANGUAGE sql STABLE AS $$
    SELECT ar.archive_number,
           c.case_number,
           c.article_code,
           v.verdict_date,
           v.outcome,
           v.imprisonment_months,
           concat_ws(' ', e.last_name, e.first_name, e.middle_name)::text
      FROM archive_records ar
      JOIN criminal_cases c ON c.case_id = ar.case_id
      JOIN verdicts v ON v.verdict_id = ar.verdict_id
      JOIN employees e ON e.employee_id = v.judge_id
     WHERE (p_article_code IS NULL OR c.article_code = p_article_code)
       AND (p_judge_id IS NULL OR v.judge_id = p_judge_id)
       AND (p_outcome IS NULL OR v.outcome = p_outcome)
       AND (p_year IS NULL OR extract(year FROM v.verdict_date)::integer = p_year)
       AND (p_min_months IS NULL OR v.imprisonment_months >= p_min_months)
       AND (p_max_months IS NULL OR v.imprisonment_months <= p_max_months)
     ORDER BY v.verdict_date DESC, c.case_number;
$$;
```

#### Разработка

- Правки файлов с `runOnChange: true` подхватываются при следующем старте.
- Правка уже применённого `001-schema.sql` или `002-indexes.sql` ни на что не повлияет: Liquibase выполняет changeset один раз. Нужно либо пересоздать базу (`docker compose down -v`), либо добавить новый changeset.

#### Критерии готовности

- [ ] `docker compose down -v`, затем `docker compose up -d`, затем `./gradlew bootRun` — схема создана с нуля, приложение стартует.
- [x] В базе 26 таблиц отчёта и три добавленные — `user_notification`, `hearing_history`, `hearing_documents`; шесть функций и процедура; 14 триггеров; ограничения EXCLUDE; 15 индексов отчёта; представление; колонки и индекс расширений.
- [ ] `./gradlew bootRun --args='--spring.liquibase.contexts=demo'` создаёт демонстрационные данные.
- [ ] Запросы из раздела 10 отчёта этапа 2 в `psql` дают ожидаемые отказы (сценарии перечислены в разделе 7).
- [ ] `fn_search_archive` отвечает и на вызов с четырьмя аргументами из отчёта этапа 2, и на вызов с фильтром по сроку наказания.

### 6.3. Фаза 2. Уровень хранения

**Цель:** код, который читает и пишет базу этапа 2, и в котором вызовы pl/pgsql-функций собраны в одном месте.

#### Шаг 1. Коды (`domain/enums`)

Kotlin-enum для значений, которые в базе записаны строками, и `AttributeConverter` для каждого. Коды записаны в базе как в отчёте этапа 2: статусы маленькими буквами, роли большими.

| Enum | Значения |
|---|---|
| `RoleCode` | `INVESTIGATOR`, `PROSECUTOR`, `PROSECUTOR_HEAD`, `JUDGE`, `COURT_CLERK`, `EVIDENCE_OFFICER`, `ADMIN` |
| `CaseStatusCode` | `registered`, `investigation`, `transferred_to_court`, `hearing`, `completed`, `archived` |
| `HearingStatus` | `scheduled`, `confirmed`, `completed`, `postponed`, `cancelled` |
| `AdmissibilityStatus` | `under_review`, `admitted`, `excluded` |
| `AttendanceStatus` | `pending`, `confirmed`, `declined`, `present`, `absent` |
| `DeadlineStatus` | `open`, `overdue`, `completed`, `cancelled` |
| `VerdictOutcome` | `conviction`, `acquittal`, `dismissal` |
| `NotificationChannel`, `DeliveryStatus` | `in_app`, `email`, `sms`; `created`, `sent`, `read`, `failed` |

Коды справочников (`RoleCode`, `CaseStatusCode`) ссылаются на строки таблиц `roles` и `case_statuses`. Идентификаторы строк не фиксированы, поэтому сервисы ищут их по коду: `DictionaryService.statusId(CaseStatusCode.HEARING)` (пакет `service`). Результаты поиска кэшируются.

#### Шаг 2. Сущности (`domain/entity`)

По одному классу на таблицу. Типы: `bigint → Long`, `integer → Int`, `date → LocalDate`, `timestamptz → OffsetDateTime`, `jsonb → String`.

| Таблица | Сущность | Колонки |
|---|---|---|
| `departments` | `Department` | `department_id`, `name`, `department_type` |
| `roles` | `Role` | `role_id`, `code`, `name` |
| `employees` | `Employee` | `employee_id`, `login`, `password_hash`, `last_name`, `first_name`, `middle_name`, `email`, `phone`, `department_id`, `is_active`, `created_at` |
| `employee_roles` | `EmployeeRole` | `employee_id`, `role_id`, `assigned_at` |
| `persons` | `Person` | `person_id`, `last_name`, `first_name`, `middle_name`, `birth_date`, `email`, `phone`, `created_at` |
| `case_categories` | `CaseCategory` | `category_id`, `code`, `name` |
| `case_statuses` | `CaseStatus` | `status_id`, `code`, `name`, `is_final` |
| `procedural_roles` | `ProceduralRole` | `procedural_role_id`, `code`, `name` |
| `evidence_types` | `EvidenceType` | `evidence_type_id`, `code`, `name` |
| `courtrooms` | `Courtroom` | `courtroom_id`, `name`, `location`, `capacity`, `is_active` |
| `criminal_cases` | `CriminalCase` | `case_id`, `case_number`, `registration_date`, `article_code`, `category_id`, `status_id`, `investigator_id`, `department_id`, `investigation_deadline`, `limitation_date`, `short_description`, `created_at`, `updated_at` |
| `case_persons` | `CasePerson` | `case_id`, `person_id`, `procedural_role_id`, `valid_from`, `valid_to`, `note` |
| `case_deadlines` | `CaseDeadline` | `deadline_id`, `case_id`, `deadline_type`, `due_at`, `description`, `status`, `created_by`, `created_at` |
| `prosecutor_profiles` | `ProsecutorProfile` | `employee_id`, `max_active_cases`, `is_available`, `specialization_note` |
| `prosecutor_categories` | `ProsecutorCategory` | `employee_id`, `category_id` |
| `prosecutor_assignments` | `ProsecutorAssignment` | `assignment_id`, `case_id`, `prosecutor_id`, `assigned_by`, `assigned_at`, `ended_at`, `reason` |
| `evidences` | `Evidence` | `evidence_id`, `case_id`, `evidence_type_id`, `description`, `received_at`, `registered_by`, `current_custodian_id`, `current_location`, `admissibility_status`, `storage_expires_at`, `status_updated_at`, `admissibility_reason`, `lost_at`, `loss_note`, `loss_registered_by` |
| `evidence_files` | `EvidenceFile` | `evidence_file_id`, `evidence_id`, `original_name`, `storage_path`, `mime_type`, `size_bytes`, `checksum_sha256`, `uploaded_by`, `uploaded_at` |
| `evidence_transfers` | `EvidenceTransfer` | `transfer_id`, `evidence_id`, `from_employee_id`, `to_employee_id`, `from_location`, `to_location`, `transferred_at`, `accepted_at`, `note` |
| `hearings` | `Hearing` | `hearing_id`, `case_id`, `judge_id`, `courtroom_id`, `starts_at`, `ends_at`, `status`, `result_summary`, `created_by`, `created_at` |
| `hearing_participants` | `HearingParticipant` | `hearing_id`, `person_id`, `attendance_status`, `notification_required`, `notified_at`, `response_at`, `updated_by` |
| `hearing_documents` | `HearingDocument` | `hearing_document_id`, `hearing_id`, `original_name`, `storage_path`, `mime_type`, `size_bytes`, `checksum_sha256`, `uploaded_by`, `uploaded_at` |
| `notifications` | `Notification` | `notification_id`, `hearing_id`, `deadline_id`, `evidence_id`, `recipient_person_id`, `recipient_employee_id`, `subject`, `body`, `channel`, `delivery_status`, `created_at`, `sent_at`, `read_at` |
| `verdicts` | `Verdict` | `verdict_id`, `case_id`, `judge_id`, `verdict_date`, `outcome`, `penalty_description`, `imprisonment_months`, `summary`, `is_final`, `effective_date`, `document_path`, `created_at` |
| `archive_records` | `ArchiveRecord` | `archive_id`, `case_id`, `verdict_id`, `archive_number`, `archived_at`, `archived_by`, `annotation` |
| `case_status_history` | `CaseStatusHistory` | `history_id`, `case_id`, `old_status_id`, `new_status_id`, `changed_by`, `changed_at`, `comment` |
| `audit_log` | `AuditLogEntry` | `audit_id`, `employee_id`, `entity_name`, `entity_id`, `action_code`, `old_data`, `new_data`, `created_at` |

Плюс сущности из миграций 006 и 008: `HearingHistory`, `UserNotification`, `HearingDocument`. Колонки, которых нет в отчёте этапа 2, добавлены расширениями: `response_at` и `updated_by` в `hearing_participants`, четыре колонки в `evidences`, `evidence_id` в `notifications`.

Правила маппинга:

- Составные ключи — `@EmbeddedId` с классом `@Embeddable`: `CasePersonId`, `HearingParticipantId`, `EmployeeRoleId`, `ProsecutorCategoryId`.
- Внешние ключи — поля `Long`, без `@ManyToOne`. Так проще: нет ленивых прокси и проблемы N+1, а связи для диаграммы классов берутся из миграций скриптом `uml/gen_domain.py`.
- Идентификаторы — `@GeneratedValue(strategy = GenerationType.IDENTITY)`: в базе `GENERATED BY DEFAULT AS IDENTITY`.
- Названия и типы колонок сверяются при старте: `ddl-auto: validate` уронит приложение, если маппинг разошёлся со схемой.

#### Шаг 3. Кто чем пишет

Репозитории лежат в `repository`. Главная таблица требования «функции не замещаются».

| Таблицы | Кто пишет | Комментарий |
|---|---|---|
| `departments`, `roles`, `employees`, `employee_roles`, `case_categories`, `case_statuses`, `procedural_roles`, `evidence_types`, `courtrooms` | JPA (`repository`) | справочники и учётные записи |
| `persons`, `case_persons` | JPA | участники дел |
| `criminal_cases` | JPA и `fn_record_verdict` | переходы проверяет `fn_check_case_status`, историю пишет триггер истории статусов |
| `case_deadlines` | JPA и процедура `pr_generate_deadline_notifications` | процедура ставит статус просрочки |
| `prosecutor_profiles`, `prosecutor_categories` | JPA | |
| `prosecutor_assignments` | **только `fn_assign_prosecutor`** | в JPA — только чтение |
| `evidences`, `evidence_files` | JPA | регистрация, файлы, смена допуска с основанием, утеря |
| `evidence_transfers` | **только `fn_transfer_evidence`** | в JPA — только чтение; правки запрещены триггером `protect_transfer_history` |
| `hearings`, `hearing_participants` | вставка — только `fn_plan_hearing`; перенос, отмена, результат, явка — JPA | конфликты судьи и зала отклоняют ограничения `EXCLUDE` |
| `hearing_documents` | JPA | документы заседания (FR-18) |
| `verdicts`, `archive_records` | **только `fn_record_verdict`** | в JPA — только чтение; триггеры проверяют роль судьи, дату и связь архивной записи с приговором того же дела |
| `notifications` | `fn_plan_hearing`, процедура `pr_generate_deadline_notifications` и сервис | уведомления лицам о заседании; уведомления о сроках; уведомления об утере и о сроке хранения доказательств |
| `user_notification`, `hearing_history` | JPA (сервис) | «Приложение Б» отчёта этапа 1 |
| `case_status_history`, `audit_log` | **только триггеры** | в JPA — только чтение |

Ограничение закрепляется кодом: у репозиториев шести таблиц — `evidence_transfers`, `prosecutor_assignments`, `verdicts`, `archive_records`, `case_status_history`, `audit_log` — объявлены только методы чтения; ни один метод изменения в коде не вызывается.

#### Шаг 4. Функции этапа 2 и их вызов

| Функция этапа 2 | Результат | Репозиторий в `dbfn/` | Кто вызывает |
|---|---|---|---|
| `fn_recommend_prosecutor(case_id)` | доступные прокуроры с нагрузкой и совпадением специализации | `ProsecutorFunctionRepository.recommend` | `ProsecutorService.recommend` (FR-13) |
| `fn_assign_prosecutor(case_id, prosecutor_id, assigned_by, reason)` | идентификатор назначения | `ProsecutorFunctionRepository.assign` | `ProsecutorService.assign` (FR-14) |
| `fn_transfer_evidence(evidence_id, to_employee_id, to_location, note)` | идентификатор передачи | `EvidenceFunctionRepository.transfer` | `EvidenceService.transfer` (FR-08) |
| `fn_plan_hearing(case_id, judge_id, courtroom_id, starts_at, ends_at, created_by)` | идентификатор заседания | `HearingFunctionRepository.plan` | `HearingService.plan` (FR-16, FR-17) |
| `fn_record_verdict(case_id, judge_id, verdict_date, outcome, …)` | идентификатор приговора | `VerdictFunctionRepository.recordVerdict` | `VerdictService.register` (FR-19) |
| `fn_search_archive(article, judge, outcome, year, min_months, max_months)` | строки архива; последние два параметра необязательные | `ArchiveFunctionRepository.search` | `ArchiveService.search` (FR-20) |
| `CALL pr_generate_deadline_notifications(as_of)` | — | `DeadlineProcedureRepository.generateNotifications` | `SystemJobs.remindAboutDeadlines` (FR-06) |

Все вызовы — native query в Spring Data-репозиториях. Hibernate выполняет такой запрос как обычный SQL, так что функция этапа 2 вызывается напрямую, без промежуточного слоя. Весь доступ к данным в основном коде идёт через Spring Data JPA; `JdbcTemplate` не используется — в тестах им лишь удобно проверять состояние базы.

```kotlin
// Скалярная функция и табличная. Имена колонок результата — те, что объявлены в RETURNS TABLE функции этапа 2.
interface ProsecutorFunctionRepository : Repository<ProsecutorAssignment, Long> {

    // FR-13
    @Query(nativeQuery = true, value = "SELECT * FROM fn_recommend_prosecutor(:caseId)")
    fun recommend(@Param("caseId") caseId: Long): List<ProsecutorCandidateRow>

    // FR-14. assignedBy подставляет сервис из сессии, а не берёт из запроса клиента.
    @Query(nativeQuery = true, value = "SELECT fn_assign_prosecutor(:caseId, :prosecutorId, :assignedBy, :reason)")
    fun assign(
        @Param("caseId") caseId: Long,
        @Param("prosecutorId") prosecutorId: Long,
        @Param("assignedBy") assignedBy: Long,
        @Param("reason") reason: String?,
    ): Long
}

// Интерфейс-проекция: Spring Data сам сопоставляет колонки функции со свойствами
interface ProsecutorCandidateRow {
    val prosecutorId: Long
    val fullName: String
    val activeCases: Long
    val specializationMatch: Boolean
}
```

```kotlin
interface DeadlineProcedureRepository : Repository<CaseDeadline, Long> {

    // FR-06. Аргумент as_of не передаётся: процедура берёт now() по умолчанию.
    @Procedure(procedureName = "pr_generate_deadline_notifications")
    fun generateNotifications()
}
```

Аннотация `@Procedure` в Spring Data JPA 4.1 лежит в пакете `org.springframework.data.jpa.repository.query`.

Проверено экспериментом на стенде проекта (Spring Boot 4.1.3, Hibernate 7.4, PostgreSQL 16):

- скалярная функция возвращает `Long`;
- табличная функция складывается в интерфейс-проекцию, причём колонки `snake_case` сопоставляются со свойствами `camelCase` без алиасов, а `date` приходит как `LocalDate`;
- аргументы `NULL` передаются корректно, даже когда пусты почти все — как бывает у `fn_search_archive`;
- исключение внутри функции приходит как `DataAccessException` с теми же SQLSTATE и текстом;
- процедура вызывается через `@Procedure`.

Правила работы с функциями:

1. `assigned_by` всегда равен текущему сотруднику из сессии. Идентификатор сотрудника не приходит из запроса клиента.
2. Если после вызова функции сервис читает сущность, которую функция поменяла, выполняется `entityManager.refresh(entity)`. Native query не обновляет уже загруженные сущности, без этого вернётся старое значение.
3. Сбрасывать изменения перед вызовом функции вручную не нужно: Hibernate сам отправляет незаписанные изменения в базу перед выполнением native query.

#### Шаг 5. Актёр для триггеров (`config`, `security`)

FR-22 требует, чтобы запись аудита содержала пользователя. Триггеры аудита и истории статусов берут его из настройки соединения `app.employee_id`:

```sql
NULLIF(current_setting('app.employee_id', true), '')::bigint
```

Значит, приложение должно выставлять настройку в каждом соединении, через которое идёт запись. Надёжнее всего делать это в обёртке источника данных: каждое соединение, выданное из пула, сразу получает значение. Забыть нельзя, работает и для JPA, и для вызовов функций.

```kotlin
@Configuration(proxyBeanMethods = false)
class DataSourceConfig {

    @Bean
    fun dataSource(properties: DataSourceProperties, currentEmployee: CurrentEmployee): DataSource =
        ActorAwareDataSource(
            properties.initializeDataSourceBuilder().type(HikariDataSource::class.java).build(),
            currentEmployee,
        )
}

class ActorAwareDataSource(
    target: DataSource,
    private val currentEmployee: CurrentEmployee,
) : DelegatingDataSource(target) {

    override fun getConnection(): Connection =
        obtainTarget().connection.also(::bindActor)

    override fun getConnection(username: String, password: String): Connection =
        obtainTarget().getConnection(username, password).also(::bindActor)

    private fun bindActor(connection: Connection) {
        connection.prepareStatement("SELECT set_config('app.employee_id', ?, false)").use { statement ->
            statement.setString(1, currentEmployee.idOrNull()?.toString() ?: "")
            statement.execute()
        }
    }
}
```

Чтобы не получить цикл зависимостей, `CurrentEmployee` читает только контекст безопасности и не обращается к репозиториям: репозиторий зависит от источника данных, значит источник данных не может зависеть от репозитория.

#### Шаг 6. Перевод ошибок СУБД (`exception`, `dbfn`)

Основной способ отказаться от операции в функциях и триггерах этапа 2 — исключение с сообщением на русском («Недопустимый переход статуса дела»). `DbErrorTranslator` достаёт из исключения Spring код SQLSTATE и превращает его в доменное исключение.

| SQLSTATE | Доменное исключение | Смысл |
|---|---|---|
| `P0001` | `BusinessRuleException` | нарушено правило; текст берётся из сообщения базы |
| `23505` | `ConflictException` | нарушена уникальность (номер дела, логин) |
| `23514`, `23502` | `BusinessRuleException` | нарушено ограничение CHECK или NOT NULL |

```kotlin
@Component
class DbErrorTranslator {

    fun <T> translate(block: () -> T): T =
        try {
            block()
        } catch (e: DataAccessException) {
            throw translate(e)
        }

    private fun translate(e: DataAccessException): RuntimeException {
        val sql = generateSequence<Throwable>(e) { it.cause }.filterIsInstance<SQLException>().firstOrNull()
        return when (sql?.sqlState) {
            "P0001" -> BusinessRuleException(cleanMessage(sql))
            "23505" -> ConflictException("Запись с такими значениями уже существует")
            else -> e
        }
    }
}
```

Репозитории — интерфейсы, поэтому перевод выполняется там, где их вызывают: сервис оборачивает вызов функции в `dbErrors.translate { … }`, а на этапе 4 тот же перевод делает общий обработчик ошибок. `cleanMessage` убирает технический префикс `ERROR:` и оставляет текст правила. Сообщения не содержат паролей, SQL и трассировок (NFR-09).

#### Шаг 7. Файлы (`storage`)

`FileStorageService` с методом `store(bytes, originalName, mimeType): StoredFile` и `load(storagePath)`.

- Файл доказательства сохраняется по пути `<app.storage.root>/evidence/<evidence_id>/<uuid>.<расширение>`, документ заседания — по пути `<app.storage.root>/hearing/<hearing_id>/<uuid>.<расширение>`.
- В `evidence_files` попадают относительный путь, имя, размер, MIME-тип и SHA-256. Для документов заседания те же метаданные пишутся в `hearing_documents`.
- Порядок: сначала файл на диск, потом строку в базу. Если запись в базу не удалась, файл удаляется.
- Тот же сервис сохраняет документ приговора (`verdicts.document_path`).
- Каталог создаётся при старте, если его нет.

#### Шаг 8. Представление `v_person_case_status`

Представление читается как DTO, а не как сущность: у одного человека с двумя ролями в одном деле две строки с теми же `person_id` и `case_id`, и сущность с таким ключом их схлопнет. В `PersonRepository` — запрос с `@Query(nativeQuery = true)`, результат — интерфейс-проекция `PersonCaseStatusRow(proceduralRole, courtOutcome, verdictDate)`.

#### Критерии готовности

- [ ] Приложение стартует с `ddl-auto: validate`: все сущности совпадают со схемой.
- [ ] Каждый репозиторий из `dbfn` вызван интеграционным тестом; успешные и отклонённые вызовы дают ожидаемый результат.
- [ ] В `audit_log.employee_id` стоит сотрудник, выполнявший операцию.
- [ ] В `service` нет SQL-строк и импортов `org.springframework.jdbc` и `org.hibernate`.
- [ ] Файл сохраняется, метаданные записываются, файл читается обратно.
- [ ] После смены допуска в `audit_log` лежат старые и новые значения статуса и основания.

### 6.4. Фаза 3. Уровень бизнес-логики

**Цель:** сервисы, которые реализуют сценарии этапа 1 поверх уровня хранения из фазы 2, с транзакциями и разграничением доступа.

#### Шаг 1. Безопасность (`security`, `config`)

Добавить зависимости в `build.gradle.kts`:

```kotlin
implementation("org.springframework.boot:spring-boot-starter-security")
testImplementation("org.springframework.boot:spring-boot-starter-security-test")
```

Без конфигурации Spring Security закроет всё приложение сгенерированным паролем, поэтому `SecurityConfig` добавляется вместе с зависимостью.

| Класс | Задача |
|---|---|
| `EmployeeUserDetailsService` | загружает сотрудника по логину вместе с ролями (`employees` + `employee_roles` + `roles`) |
| `EmployeePrincipal` | идентификатор, логин и роли сотрудника |
| `CurrentEmployee` | отвечает на вопрос «кто выполняет операцию»; единственный источник идентификатора для сервисов |
| `PasswordEncoderConfig` | `BCryptPasswordEncoder`: адаптивный хеш с индивидуальной солью (NFR-04) |
| `SecurityConfig` | цепочка фильтров: статика открыта, остальное требует входа; `@EnableMethodSecurity` для `@PreAuthorize` |

Схема `SecurityConfig` для фронтенда внутри приложения (детали — раздел 9):

```kotlin
@Bean
fun securityFilterChain(http: HttpSecurity): SecurityFilterChain =
    http
        .authorizeHttpRequests {
            it.requestMatchers("/", "/index.html", "/css/**", "/js/**", "/actuator/health").permitAll()
            it.requestMatchers("/api/auth/**").permitAll()
            it.anyRequest().authenticated()
        }
        .csrf { it.csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse()) }
        .build()
```

Роли в сессии не кэшируются. `Authentication` собирается из базы на каждый запрос по идентификатору сотрудника в сессии, поэтому блокировка учётной записи и смена роли действуют уже на следующем запросе (FR-02).

Проверка доступа двух уровней (NFR-03):

- роль — аннотацией на методе сервиса: `@PreAuthorize("hasAnyRole('PROSECUTOR_HEAD','ADMIN')")`;
- право на объект — в коде сервиса: следователь работает только со своими делами, прокурор — с делами, назначенными ему.

Для тестов — аннотация `@WithEmployee("orlova")`: выполняет тест от имени настоящего сотрудника из базы.

#### Шаг 2. Сервисы (`service`)

| Сервис | Операции | FR | UC |
|---|---|---|---|
| `AuthService` | проверка логина и пароля, вход | FR-01 | UC-1 |
| `AccountService` | создать и заблокировать учётную запись, сменить роли, вести справочники | FR-02 | UC-1 |
| `CaseService` | создать дело, карточка, реквизиты, сменить статус, список с фильтрами | FR-03, FR-04 | UC-2 |
| `PersonService` | лицо, связь с делом с процессуальной ролью, статус «лицо — дело» | FR-05, FR-23 | UC-2 |
| `DeadlineService` | срок дела, закрыть, отменить, мои предупреждения | FR-06 | UC-7 |
| `EvidenceService` | регистрация, файл, передача, допуск с основанием, утеря, история владения | FR-07 – FR-11 | UC-3 |
| `ProsecutorService` | профиль, категории, рекомендация, назначение | FR-12 – FR-14 | UC-4 |
| `HearingService` | календарь, свободные слоты, план, перенос, отмена, явка, результат, документы | FR-15 – FR-18 | UC-5 |
| `VerdictService` | зарегистрировать итоговое решение | FR-19 | |
| `ArchiveService` | архивная запись дела, поиск по архиву, в том числе по сроку наказания; результаты — в пределах доступа сотрудника | FR-19, FR-20 | UC-6 |
| `StatisticsService` | показатели по судьям за период | FR-21 | UC-6 |
| `NotificationService` | мои уведомления, отметить прочитанным, создать уведомления по событию | FR-17 | UC-5 |
| `AuditService` | журнал и история объекта, только чтение | FR-22, NFR-12 | UC-7 |
| `DictionaryService` | код справочника → идентификатор строки, с кэшем | — | — |

Правила для всех сервисов:

- Сервис не содержит SQL. Обращения к базе — только через `repository`, `dbfn`, `storage`. Из `EntityManager` сервис использует только `refresh()` после вызова функции (правило 2 шага 4 фазы 2).
- Записывающая операция помечается `@Transactional` (NFR-05).
- Вход — `…Command` с ограничениями Bean Validation, выход — `…Result`. Сущности наружу не отдаются.
- Аннотации валидации в Kotlin-классах ставятся на поле: `@field:NotBlank`. Иначе аннотация попадёт в параметр конструктора и не сработает.
- Идентификатор сотрудника берётся только из `CurrentEmployee`.

#### Шаг 3. Правила (`service/policy`)

Правила не обращаются к базе и покрываются юнит-тестами.

**Статус дела.** Стадии из отчёта этапа 1: регистрация, расследование, передача в суд, рассмотрение, завершение, архивирование.

```text
registered → investigation → transferred_to_court → hearing → completed → archived
```

Допустимость перехода проверяется дважды: `CaseStatusPolicy` в сервисе даёт понятное сообщение, триггер `fn_check_case_status` страхует от обхода. Завершить дело можно только при наличии итогового приговора.

**Статус заседания.** Состояния из отчёта этапа 1: запланировано, подтверждено, проведено, перенесено, отменено.

| Из | В |
|---|---|
| `scheduled` | `confirmed`, `postponed`, `cancelled`, `completed` |
| `confirmed` | `postponed`, `cancelled`, `completed` |
| `postponed` | `confirmed`, `postponed`, `cancelled`, `completed` |
| `cancelled`, `completed` | конечные |

Перенос меняет время в той же записи, прежнее время сохраняется в истории.

**Явка.** `pending → confirmed | declined → present | absent`. Прочтение уведомления — другое состояние, явку не подтверждает.

**Допуск доказательства.** `under_review → admitted | excluded`. Допуск меняется с указанием основания.

**Матрица доступа.** Зафиксирована по описаниям ролей отчёта этапа 1; та же матрица — в разделе 5.3 отчёта этапа 3.

| Операция | Следователь | Прокурор | Рук. прокуратуры | Судья | Секретарь | Сотр. хранения | Админ |
|---|---|---|---|---|---|---|---|
| Дело, участники, сроки | ✓ | | | | | | ✓ |
| Сменить статус дела | ✓ | | | ✓ | ✓ | | ✓ |
| Зарегистрировать доказательство, файл | ✓ | | | | | ✓ | ✓ |
| Передать доказательство | держатель | | | | | держатель | |
| Сменить допуск доказательства | ✓ | | | | | ✓ | ✓ |
| Зарегистрировать утерю доказательства | ✓ | | | | | ✓ | ✓ |
| Профили прокуроров | | | ✓ | | | | ✓ |
| Рекомендовать и назначить прокурора | | | ✓ | | | | ✓ |
| Спланировать, перенести, отменить заседание | | | | | ✓ | | ✓ |
| Зафиксировать явку | | | | | ✓ | | ✓ |
| Зафиксировать результат заседания | | | | ✓ | ✓ | | |
| Прикрепить документы заседания | | | | ✓ | ✓ | | ✓ |
| Вынести приговор | | | | ✓ | | | |
| Поиск в архиве, статистика | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| Журнал аудита | свои | свои | свои | свои | свои | свои | весь |
| Учётные записи, справочники | | | | | | | ✓ |

«Держатель» — операция доступна, только если сотрудник является текущим держателем доказательства. Чтение дел: следователь видит свои, прокурор — назначенные ему, секретарь и админ — все.

#### Шаг 4. Ключевые сценарии

**Передача доказательства (FR-08, NFR-06).** Два параллельных запроса на передачу могут оба пройти проверку «текущий держатель», если каждый прочитает состояние до того, как второй зафиксирует изменения. Поэтому проверка держателя выполняется под блокировкой строки: второй запрос ждёт фиксации первого, перечитывает держателя и получает отказ.

```kotlin
@Transactional
@PreAuthorize("hasAnyRole('EVIDENCE_OFFICER','INVESTIGATOR')")
fun transfer(command: TransferEvidenceCommand): EvidenceTransferResult {
    val me = currentEmployee.requireId()

    val evidence = evidenceRepository.findByIdForUpdate(command.evidenceId)
        ?: throw NotFoundException("Доказательство не найдено")
    // Блокировка строки гарантирует, что параллельный запрос увидит нового держателя
    if (evidence.currentCustodianId != me) {
        throw ConflictException("Передать доказательство может только текущий держатель")
    }
    // Утерянное доказательство по цепочке не передаётся (FR-11)
    if (evidence.lostAt != null) {
        throw BusinessRuleException("Утерянное доказательство передать нельзя")
    }

    val transferId = functionRepository.transfer(command.evidenceId, command.toEmployeeId, command.toLocation, command.note)

    // Держателя и место хранения поменяла функция — перечитываем
    entityManager.refresh(evidence)

    return toResult(evidence, transferId)
}
```

```kotlin
interface EvidenceRepository : JpaRepository<Evidence, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from Evidence e where e.id = :id")
    fun findByIdForUpdate(@Param("id") id: Long): Evidence?
}
```

**Допуск доказательства (FR-09).** `changeAdmissibility(command)` требует основание: в команде `@field:NotBlank reason`. В одной транзакции обновляются `admissibility_status`, `admissibility_reason` и `status_updated_at`. Триггер аудита записывает строку до и после изменения, поэтому прежний статус с прежним основанием остаётся в `audit_log.old_data`. Историю изменений для карточки отдаёт `AuditService.objectHistory("evidences", id)`.

**Утеря и срок хранения (FR-11).** `registerLoss(evidenceId, note)` заполняет `lost_at`, `loss_note` и `loss_registered_by` и создаёт держателю уведомление в `notifications` со ссылкой на доказательство. `SystemJobs.remindAboutStorageExpiry` раз в сутки находит не утерянные доказательства, у которых `storage_expires_at` наступает в течение 3 дней, и создаёт держателю уведомление «Истекает срок хранения». Повтор не создаётся: перед вставкой проверяется, есть ли уже уведомление с такими `evidence_id`, получателем и темой.

**Назначение прокурора (FR-13, FR-14).**

1. `recommend(caseId)` вызывает `fn_recommend_prosecutor`: только доступные прокуроры, первыми — с совпадающей специализацией, дальше по нагрузке. Пустой список — сообщение «подходящих кандидатов нет».
2. Пользователь выбирает кандидата. Если выбран не первый рекомендованный, причина обязательна (правило сервиса); при несовпадении специализации причину требует и функция этапа 2.
3. `assign` вызывает `fn_assign_prosecutor` с `assigned_by` = текущий сотрудник. Предыдущее назначение закрывается датой в `ended_at`.

**Планирование заседания (FR-16, FR-17, «Приложение Б»).**

1. Проверить роль (`COURT_CLERK` или `ADMIN`), статус дела, время и роль судьи.
2. Вызвать `fn_plan_hearing`: функция создаёт заседание, участников из лиц дела (роль действует на дату заседания) и уведомления лицам в `notifications`. Конфликт судьи или зала отклоняет ограничение `EXCLUDE`; переводчик ошибок вернёт `BusinessRuleException` с текстом «Судья уже занят в указанное время».
3. Сохранить запись `hearing_history` с событием `HEARING_CREATED`.
4. Для каждого сотрудника-адресата создать `user_notification` и отправить сигнал — в одной транзакции с остальным.
5. Перевести дело в `hearing`, если оно было в `transferred_to_court`.

```kotlin
interface NotificationSignalRepository : Repository<UserNotification, Long> {

    // Сигнал внутри той же транзакции, что и INSERT. В канале только идентификатор записи,
    // и он передаётся параметром. Приведение к text обязательно: колонка void без него приходит как PGobject.
    @Query(nativeQuery = true, value = "SELECT pg_notify('presumption_notifications', :payload)::text")
    fun publish(@Param("payload") payload: String): String?
}
```

Сервис вызывает `publish(saved.id.toString())` после сохранения каждой записи уведомления.

Перенос и отмена идут по той же схеме с событиями `HEARING_RESCHEDULED` и `HEARING_CANCELLED` и новыми уведомлениями. Уникальность `(recipient_employee_id, hearing_history_id)` защищает от дублей.

**Явка и результат заседания (FR-17, FR-18).** `recordAttendance(hearingId, participantId, status)` меняет `attendance_status`, проставляет `response_at` и `updated_by`. `recordResult(hearingId, summary)` переводит заседание в `completed`. `attachDocument(hearingId, file)` сохраняет файл через `FileStorageService` и записывает метаданные в `hearing_documents`; доступно судье и секретарю. Карточка дела показывает хронологию заседаний и прикреплённые материалы.

**Приговор и архив (FR-19).**

1. `VerdictService.register`: судьёй всегда выступает текущий пользователь; дело должно быть в судебном рассмотрении; для обвинительного приговора нужно наказание.
2. Функция этапа 2 `fn_record_verdict` одной операцией сохраняет итоговый приговор, переводит дело в `completed`, создаёт архивную запись с номером из `archive_number_seq` и переводит дело в `archived`. Отдельной операции архивирования нет — так задано в разделе 8 отчёта этапа 2. Триггеры проверяют роль судьи, дату и связь архивной записи с приговором.

**Презумпция невиновности (FR-23).** В коде нет поля или метода «виновен». `PersonCaseStatus` держит `proceduralRole` и `courtOutcome` раздельно. Регистрация приговора не трогает `case_persons`.

**Сроки (FR-06).** `DeadlineService` создаёт, закрывает и отменяет сроки. `SystemJobs.remindAboutDeadlines` вызывает процедуру.

**Поиск по архиву (FR-20).** `ArchiveService.search(command)` передаёт функции все фильтры сразу: статью, судью, результат, год и, если задан, срок наказания. Фильтрация идёт внутри `fn_search_archive`. Пустой результат — сообщение «ничего не найдено».

#### Шаг 5. Фоновые задачи (`job`)

| Задача | Расписание | Что делает |
|---|---|---|
| `SystemJobs.remindAboutDeadlines` | каждые 15 минут | вызывает `pr_generate_deadline_notifications`: напоминания за 3 дня, отметка просрочки, уведомление о нарушении срока |
| `SystemJobs.remindAboutStorageExpiry` | раз в сутки, в 9:00 | уведомление держателю за 3 дня до `storage_expires_at` доказательства, одно на доказательство (FR-11) |

Задачи выполняются от имени системы, `app.employee_id` пуст.

#### Шаг 6. Транзакции и данные

- `@Transactional` на уровне сервисов. Функции этапа 2 и записи JPA попадают в одну транзакцию: при ошибке откатывается всё (NFR-05).
- Файлы пишутся на диск до транзакции.
- Фоновые задачи выполняются без сотрудника: `app.employee_id` пуст, и `employee_id` в аудите остаётся пустым.
- `open-in-view: false`: сессия Hibernate не живёт до конца HTTP-запроса, сервисы возвращают DTO, а не сущности.

#### Критерии готовности

- [ ] Все операции из таблицы сервисов имеют Command и Result.
- [ ] Каждый сценарий «ключевые сценарии» покрыт интеграционным тестом, включая отказы.
- [ ] Запрос запрещённой операции от чужой роли даёт `ForbiddenException`, состояние базы не меняется.
- [ ] Два параллельных запроса передачи дают один успех и один конфликт.
- [ ] FR-09, FR-11, FR-18 и FR-20 работают на объектах из расширений (фаза 1).
- [ ] `./gradlew test` зелёный.

### 6.5. Фаза 4. Диаграмма классов

Готово. Требование этапа 3 — диаграмма классов, представляющая общую архитектуру системы. Источник — PlantUML в папке `uml/`; рендер — `bash uml/render.sh <plantuml.jar> uml` (раскладка Graphviz). Проверено на PlantUML 1.2026.10: jar из релиза на GitHub либо `brew install plantuml`, тогда jar — `$(brew --prefix)/opt/plantuml/libexec/plantuml.jar`.

| Файл | Что показывает |
|---|---|
| `uml/architecture.puml` | общую архитектуру: уровни отчёта этапа 1 в виде пакетов, классы каждого пакета, направления зависимостей |
| `uml/functions.puml` | требование «функции используются»: сервис → интерфейс `dbfn` → функция или процедура этапа 2, по одному вызову на функцию |
| `uml/domain-cases.puml`, `domain-evidence-hearings.puml`, `domain-verdict-notifications.puml` | модель хранения тремя фрагментами: 29 классов, первичные и внешние ключи, главные поля с типами Kotlin, кратности связей |
| `uml/prosecutor-assignment.puml` | сценарий UC-4 «Назначить ответственного прокурора» от запроса до базы — диаграмма последовательности |
| `uml/domain-*-full.puml`, `domain-full.puml` | те же классы со всеми полями; три фрагмента `*-full` вошли в приложение А отчёта |

Готовые рисунки — `uml/png/*.png` и `uml/svg/*.svg`. Сценарии в `uml/`:

| Сценарий | Что делает |
|---|---|
| `gen_domain.py` | собирает `domain*.puml` из сущностей JPA и внешних ключей миграций: класс, таблица, ключи, поля с типами Kotlin, связи с кратностями |
| `check_names.py` | сверяет имена на всех диаграммах с кодом: классы, методы, поля, функции, параметры, триггеры, таблицы, индексы. Выдуманное имя не пройдёт |
| `render.sh` | рендерит все `.puml` в `uml/png` и `uml/svg`, добавляя отступы внутри блоков классов |

Правила:

1. Имена классов, методов, полей и функций берутся из пакетов и миграций, а не придумываются. После любой правки кода или диаграмм выполняется `python3 -I uml/check_names.py .` — все шесть файлов должны пройти.
2. Рисунки модели хранения не правятся вручную: группы и главные поля задаются в настройках `gen_domain.py`, затем `python3 -I uml/gen_domain.py .`.
3. В элементе `database` нельзя объявлять методы, поэтому база изображается классом со стереотипом `<<database>>`; слова `actor`, `exception`, `controller` в PlantUML служебные — псевдонимами не используются.

### 6.6. Фаза 5. Отчёт

Готово: `docs/Отчет_этап_3_Presumption.docx` и `docs/Отчет_этап_3_Presumption.pdf`, 36 страниц. Оформление — как в отчётах этапов 1 и 2 (снято по файлу отчёта этапа 2): Letter, Times New Roman 13, заголовки 14/13, шапка курсивом, номер страницы по центру, таблицы в рамке с подложенной строкой заголовка.

Структура отчёта:

1. **Исходные положения.** Что взято из этапов 1 и 2; требования этапа 3 и где выполнено каждое.
2. **Уточнения по сравнению с предыдущими отчётами.** Gradle вместо Maven и миграции вместо скриптов; расширения под FR-09, FR-11, FR-18 и FR-20, включая дополнение `fn_search_archive`; `user_notification` и `hearing_history` из «Приложения Б» и ответы о явке; решения раздела 12; список «Добавлено сверх отчётов»; соответствие механизмов целостности раздела 6 отчёта этапа 2.
3. **Диаграмма классов.** Шесть рисунков из раздела 6.5 с пояснениями (альбомные страницы).
4. **Уровень хранения.** Миграции и флаги `runOnChange`, `splitStatements`, `context`; таблица «сущность ↔ таблица»; таблицы «кто чем пишет» и «функции этапа 2 и их вызов»; native query и `@Procedure`; актёр для триггеров; перевод ошибок СУБД; файлы; представление и индексы.
5. **Уровень бизнес-логики.** Сервисы; таблица «правило → где реализовано → почему»; матрица доступа; транзакции и конкурентный доступ; фоновые задачи и уведомления в реальном времени; обработка ошибок.
6. **Тестирование.** Подход; сценарии раздела 10 отчёта этапа 2; функции этапа 2 и требования этапа 1; результаты (74 теста); проверка собранного JAR и демо-сценарий.
7. **Инструкция по запуску.** Раздел 5 этого файла.
8. **Заключение.** Список использованных источников. Приложение А — классы хранения со всеми полями.

Сборка отчёта — `docs/src` (`node generate.js`, содержимое в `content.js` и `content2.js`, оформление в `lib.js`). Команда `bash docs/src/build.sh` собирает DOCX и PDF в два прохода: номера страниц содержания берутся из первого рендера PDF и подставляются во второй. Нужны `node` с пакетами из `docs/src/package.json`, Python с `defusedxml`, LibreOffice и poppler.

## 7. Тестирование

### Инфраструктура

- Интеграционные тесты поднимают PostgreSQL в Testcontainers. Миграции накатываются при каждом прогоне, поэтому проверяются тоже.
- Контейнер подключён бином `PostgresTestConfig`: один контейнер на все классы с общим контекстом Spring. Тестовый класс помечается аннотацией `@IntegrationTest` или наследует `ScenarioTest`.
- Профиль `test` выключает фоновые задачи и слушатель уведомлений, чтобы они не мешали сценариям, и включает определение утечек соединений в пуле.
- Тесты не помечаются `@Transactional`: проверка «операция отклонена» ломает общую транзакцию. Данные между классами не очищаются, поэтому каждый тест берёт уникальные номера и, где меняет профили, заводит новых сотрудников.
- Тест от имени сотрудника — аннотация `@WithEmployee("логин")` или помощник `asEmployee("логин") { … }`; оба подставляют настоящего сотрудника из базы.
- Отчёт о прогоне: `build/reports/tests/test/index.html`.

### Сценарии отчёта этапа 2

Таблица «Проверка модели на сценариях использования» выполняется интеграционными тестами; там, где написано «прямым SQL», ограничение проверяется в обход приложения.

| Сценарий | Ожидаемый результат | Тест |
|---|---|---|
| Создать дело с уже существующим `case_number` | отклоняется ограничением UNIQUE | `CaseIT` |
| Перевести дело из `registered` напрямую в `archived` | триггер статусов отклоняет переход — политикой и прямым SQL | `CaseIT` |
| Назначить прокурора от имени сотрудника без роли `PROSECUTOR_HEAD` или `ADMIN` | операция отклонена | `ProsecutorAssignmentIT` |
| Назначить недоступного прокурора или превысить `max_active_cases` | функция не создаёт назначение | `ProsecutorAssignmentIT` |
| Передать доказательство сотрудником, который не является текущим держателем | отклоняется — сервисом и прямым SQL | `EvidenceIT` |
| Создать пересекающиеся заседания для одного судьи или зала | ограничение `EXCLUDE` отклоняет конфликт; два параллельных запроса дают один успех и один отказ | `HearingIT` |
| Создать второй итоговый приговор по одному делу | частичный уникальный индекс не допускает запись — прямым SQL | `VerdictIT` |
| Создать архивную запись со ссылкой на приговор другого дела | триггер архива отклоняет операцию — прямым SQL | `VerdictIT` |
| Изменить или удалить запись в `evidence_transfers` | триггер `protect_transfer_history` отклоняет операцию — прямым SQL | `EvidenceIT` |

### Сценарии отчёта этапа 1

| Тест | Что проверяет | FR |
|---|---|---|
| `ApplicationIT` | контекст поднимается; в базе таблицы, функции, процедура, триггеры и индексы этапа 2; демо-данные без профиля `demo` не накатываются | — |
| `AuthIT` | вход открывает сессию; неверный пароль и заблокированная учётная запись отклонены; смена роли действует на следующем запросе | FR-01, FR-02 |
| `CaseIT` | регистрация и стадии дела; повторный номер; актёр в истории статусов и в `audit_log`; следователь видит только свои дела, в том числе в списке дел лица | FR-03, FR-04, FR-22 |
| `ProsecutorAssignmentIT` | первым — прокурор нужной специализации; назначение и переназначение; лимит и доступность — функцией этапа 2; прокурор видит только назначенные дела | FR-12 – FR-14 |
| `EvidenceIT` | передача держателем; отказ не держателю; два потока передают одновременно — один успех, один конфликт; неизменность истории; допуск с основанием; утеря и уведомление; напоминание о сроке хранения один раз; файл | FR-07 – FR-11, NFR-06 |
| `HearingIT` | планирование через `fn_plan_hearing`: участники, уведомления лицам и сотрудникам; проверки времени и роли самой функцией; конфликты судьи и зала — `EXCLUDE`, в том числе параллельные; отмена освобождает слот; перенос без дублей; явка и результат; при конфликте не создаётся ничего | FR-15 – FR-18, NFR-05 |
| `VerdictIT` | `fn_record_verdict` регистрирует приговор, завершает дело и создаёт архивную запись; отказа не судье и по повторному приговору — самой функцией; роль судьи и соответствие приговора делу — триггерами; приговор не меняет процессуальный статус лица | FR-19, FR-23 |
| `ArchiveSearchIT` | поиск по архиву со всеми фильтрами, включая срок наказания; пустой результат — сообщение; чужое дело не находится и не читается | FR-19, FR-20 |
| `DeadlineIT` | процедура создаёт напоминание и сообщение о нарушении по одному разу, отмечает просрочку | FR-06 |
| `StatisticsIT` | доли исходов и средний срок только по приговорам с назначенным сроком | FR-21 |
| `AuditIT` | администратор видит весь журнал, остальные — только свои действия; записи не меняются и не удаляются даже прямым SQL | FR-22, NFR-12 |
| `HttpIT` | 401 в JSON без входа; Swagger и описание API открыты; у каждой операции есть краткое описание; вход требует CSRF; коды 400, 404, 405 и 422 с понятными сообщениями; выход закрывает сессию | FR-01, NFR-03, NFR-09 |
| `CaseStatusPolicyTest`, `HearingStatusPolicyTest` | правила переходов без базы | FR-04, FR-16 |

Итог последнего прогона — в разделе 13.

### Нагрузочный тест

NFR-08 проверяется на этапе 4: 10 000 дел, 20 пользователей, 95-й перцентиль поиска и календаря не выше 3 секунд. Сценарий JMeter — по образцу сценария из лабораторной работы № 1.

## 8. Соответствие требованиям

### Функциональные требования

| FR | Требование | Реализация |
|---|---|---|
| FR-01 | Вход по логину и паролю, сессия с правами роли | `AuthService`, `EmployeeUserDetailsService`, BCrypt |
| FR-02 | Учётные записи, блокировка, роли; роль действует со следующего запроса | `AccountService`; роли читаются из базы на каждый запрос |
| FR-03 | Регистрация дела с уникальным номером | `CaseService.create`; Bean Validation + UNIQUE |
| FR-04 | Статус дела по допустимым переходам | `CaseService.changeStatus`; `CaseStatusPolicy` + `fn_check_case_status` |
| FR-05 | Участники дела, роль на каждую связь | `PersonService.linkToCase` |
| FR-06 | Предупреждения за 3 дня и в день просрочки | `case_deadlines`; `SystemJobs.remindAboutDeadlines` → `pr_generate_deadline_notifications` |
| FR-07 | Карточка доказательства | `EvidenceService.register` |
| FR-08 | Цепочка владения | `EvidenceService.transfer` → `fn_transfer_evidence` |
| FR-09 | Допуск доказательства с основанием | `EvidenceService.changeAdmissibility`; основание — в колонке `admissibility_reason`, старые и новые значения — в `audit_log` |
| FR-10 | Файл доказательства | `EvidenceService.attachFile` + `FileStorageService` |
| FR-11 | Предупреждение о хранении: утеря и срок | `EvidenceService.registerLoss`, `SystemJobs.remindAboutStorageExpiry`; уведомления в `notifications` со ссылкой на доказательство |
| FR-12 | Профили прокуроров | `ProsecutorService.updateProfile` |
| FR-13 | Рекомендация прокурора | `ProsecutorService.recommend` → `fn_recommend_prosecutor` |
| FR-14 | Ручное назначение с причиной | `ProsecutorService.assign` → `fn_assign_prosecutor` |
| FR-15 | Календарь заседаний с фильтрами | `HearingService.calendar` |
| FR-16 | Планирование заседания, конфликт судьи или зала | `HearingService.plan`, `reschedule`, `cancel` → `fn_plan_hearing`; ограничения `EXCLUDE` |
| FR-17 | Уведомления и явка | `NotificationService`, `user_notification`, `pg_notify`; `HearingService.recordAttendance` |
| FR-18 | Результат заседания | `HearingService.recordResult`, `attachDocument`; таблица `hearing_documents` |
| FR-19 | Приговор и архив | `VerdictService.register` → `fn_record_verdict`; `ArchiveService` — запись и поиск в пределах доступа |
| FR-20 | Поиск в архиве | `ArchiveService.search` → `fn_search_archive` с фильтром по сроку наказания |
| FR-21 | Статистика за период | `StatisticsService.summary` |
| FR-22 | Журнал аудита | триггеры → `audit_log`; `AuditService` читает; `ActorAwareDataSource` передаёт сотрудника |
| FR-23 | Презумпция невиновности | `v_person_case_status`; нет поля «виновен»; приговор не меняет `case_persons` |

### Нефункциональные требования

| NFR | Требование | Механизм | Когда |
|---|---|---|---|
| NFR-01 | Развёртывание на helios | один JAR, переменные окружения, миграции при старте | этап 4 |
| NFR-02 | Разделение слоёв | правила зависимостей раздела 2 | этап 3 |
| NFR-03 | Проверка роли и права на объект | `@PreAuthorize` + проверки в сервисе | этап 3 |
| NFR-04 | Хранение паролей | BCrypt с солью у каждого пароля | этап 3 |
| NFR-05 | Атомарность | `@Transactional`; тест на откат в `HearingIT` | этап 3 |
| NFR-06 | Конкурентная передача доказательства | блокировка строки + `fn_transfer_evidence` | этап 3 |
| NFR-07 | Русскоязычный интерфейс от 1280 × 720 | верстка и тексты страниц; проверено в браузере 1280 × 720 по ролям | готово |
| NFR-08 | 95 % запросов поиска и календаря до 3 секунд | индексы этапа 2; нагрузочный тест JMeter | этап 4 |
| NFR-09 | Сообщения без паролей, SQL и трассировок | доменные исключения; общий обработчик ошибок; формы показывают сообщение сервера; технические сведения — в журнал сервера | готово |
| NFR-10 | Воспроизводимость | версии зафиксированы Gradle; раздел 5 | готово |
| NFR-11 | Резервное копирование | `pg_dump` базы и копия каталога `storage` одним скриптом | этап 4 |
| NFR-12 | Целостность аудита | триггер запрета изменений; репозиторий `audit_log` только на чтение; администратор видит весь журнал, остальные — свои действия | этап 3 |

## 9. Этап 4. Уровень представления

REST API, вход, CSRF, Swagger и поток SSE реализованы ещё на этапе 3. На этапе 4 к ним добавлены страницы интерфейса: их данные и действия идут через те же операции REST.

### Статические страницы

Интерфейс — чистые HTML, CSS и JavaScript без фронтенд-фреймворка и без сборки, как выбрано в отчёте этапа 1 (раздел 5). Файлы лежат в `src/main/resources/static/`, Spring Boot раздаёт их сам и укладывает в тот же JAR. Интерфейс русскоязычный и рассчитан на окно от 1280 × 720 (NFR-07).

| Файл | Экран | Что делает | Сценарий |
|---|---|---|---|
| `login.html` | вход | вход по логину и паролю, возврат к прерванной странице | UC-1 |
| `index.html` | рабочий стол | показатели по роли, дела, ближайшие заседания, уведомления и напоминания | — |
| `cases.html` | реестр дел | фильтры в адресе страницы, регистрация дела | UC-2 |
| `case.html` | карточка дела | линия стадий; вкладки: участники, сроки, доказательства, прокурор, заседания, приговор и архив, история статусов | UC-2, UC-7 |
| `persons.html` | лица | поиск, добавление лица, карточка с ролями в делах и итогом суда | FR-05, FR-23 |
| `evidence.html` | доказательство | файлы, допуск с основанием, передача, утеря, цепочка владения, история изменений | UC-3 |
| `prosecutors.html` | прокуроры | профили, нагрузка, ведение профиля, назначение на дело по рекомендации | UC-4 |
| `hearings.html` | заседания | неделя по дням и список за период с фильтрами, планирование заседания | UC-5 |
| `hearing.html` | заседание | явка участников, документы, перенос, отмена, итог | UC-5 |
| `archive.html` | архив и статистика | поиск по архиву и показатели судей за период | UC-6 |
| `audit.html` | журнал действий | записи с изменениями «было → стало», ссылки — названиями сотрудников, дел и справочников; администратор видит всё, остальные — свои действия | UC-7 |
| `admin.html` | администрирование | учётные записи и роли, залы, подразделения, справочники | FR-02 |

### Как устроены страницы

| Файл в `static/js/` | Назначение |
|---|---|
| `api.js` | обёртка над `fetch`: JSON, CSRF-токен из cookie `XSRF-TOKEN`, уход на страницу входа при 401; ошибка сервера превращается в `ApiError` с сообщением для пользователя |
| `ui.js` | элементы интерфейса: таблицы, поля и формы, диалоги, сообщения, вкладки, кнопки действий |
| `format.js` | русские названия кодов справочников, типов контрольных сроков и колонок журнала, форматирование дат и размеров |
| `shell.js` | общая оболочка: `startPage()` проверяет вход, рисует шапку с меню по ролям, держит значок непрочитанных и подписку на поток SSE |
| `data.js`, `parts.js` | сотрудники для форм, линия стадий дела, изменения журнала с названиями ссылок, диалог назначения прокурора |
| `pages/*.js` | по файлу на страницу |

Правила, по которым собраны страницы:

- **Одна точка входа.** Каждая страница начинается с `startPage(init)`: без сессии сотрудник уходит на страницу входа и после него возвращается назад; `init` получает контекст — сотрудника, справочники и проверку ролей `ctx.can(…)`.
- **Действия по правилам сервера.** Кнопка появляется только тому, кому сервер разрешил операцию: «Передать доказательство» видит лишь текущий держатель, «Зарегистрировать приговор» — судья по делу в судебном рассмотрении. Проверка на сервере остаётся главной: интерфейс лишь не предлагает заведомо отказное действие.
- **Состояние — в адресе страницы.** Фильтры, номер страницы списка и открытая вкладка лежат в адресе, поэтому обновление и возврат из карточки их не сбивают.
- **Понятные ошибки (NFR-09).** Пустые обязательные поля отмечаются до отправки; ответ сервера показывается в той же форме — общее сообщение в окне, ошибки полей под самими полями; отказ в доступе и «не найдено» — отдельной страницей с сообщением сервера.
- **Данные экранируются.** Всё, что пришло с сервера, вставляется в разметку через `esc()`.

### Разработка страниц

Собирать JAR после каждой правки не нужно: приложение запускается с `--spring.web.resources.static-locations=file:<проект>/src/main/resources/static/` и берёт страницы прямо из исходников. Ответы статики помечены `Cache-Control: no-cache`, поэтому браузер каждый раз сверяет их с сервером и не показывает устаревшую страницу.

### Проверка интерфейса

Страницы проверены в браузере 1280 × 720 по ролям на одном деле, доведённом от регистрации до архива: следователь (регистрация дела, участники, сроки, доказательство, файл, передача, стадии), прокурорский руководитель (назначение по рекомендации, профиль прокурора), секретарь суда (планирование, явка, документ, перенос), судья (приговор с документом), администратор (учётные записи, роли, блокировка, залы, подразделения, журнал). Проверены сообщения об отказах: неверный пароль, заблокированная учётная запись, доступ к чужому разделу, занятый номер дела, отсутствие основания, неверное время заседания.

Порядок показа из `docs/Демо-интерфейс.md` репетирован на свежей демонстрационной базе от начала до конца: все девять шагов и каждая строка таблицы отказов. По репетиции исправлены счётчики рабочего стола, названия типов сроков, вид журнала действий и кнопка «Сбросить» (находки 19 – 22 в разделе 13).

### Что осталось на этапе 4

- [x] Страницы интерфейса по сценариям UC-1 – UC-7.
- [x] NFR-07: русский язык, окно от 1280 × 720.
- [x] NFR-09: понятные сообщения об ошибках.
- [ ] NFR-08: нагрузочный тест JMeter — 10 000 дел, 20 пользователей, p95 ≤ 3 с.
- [ ] NFR-11: скрипт резервного копирования.
- [ ] NFR-01: развёртывание на helios по разделу 5.
- [ ] Итоговый отчёт с этапами 1 – 4 и презентация.

### REST API

Реализовано 70 операций; полный актуальный перечень — в Swagger UI. Все адреса из таблицы ниже существуют.

| Метод и адрес | Назначение | FR |
|---|---|---|
| `POST /api/auth/login`, `POST /api/auth/logout`, `GET /api/auth/me`, `POST /api/auth/password` | вход, выход, текущий сотрудник, смена пароля | FR-01 |
| `GET /api/employees`, `GET /api/employees/{id}` | справочник сотрудников для форм | — |
| `GET/POST /api/admin/accounts`, `POST /api/admin/accounts/{id}/block`, `PUT /api/admin/accounts/{id}/roles` | учётные записи и роли | FR-02 |
| `GET /api/dictionaries` (у элементов справочников есть идентификаторы строк — по ним интерфейс называет ссылки в журнале действий), `GET /api/courtrooms` (по умолчанию активные залы, с `includeInactive=true` — все), `POST /api/courtrooms` (повторное название — 409), `POST /api/courtrooms/{id}/active`, `POST /api/departments` | справочники | — |
| `GET /api/cases`, `POST /api/cases`, `GET/PATCH /api/cases/{id}`, `POST /api/cases/{id}/status`, `GET /api/cases/{id}/history` | реестр дел и статусы | FR-03, FR-04 |
| `GET/POST /api/cases/{id}/persons`, `POST /api/cases/{id}/persons/{personId}/unlink` | участники дела | FR-05 |
| `GET/POST /api/cases/{id}/deadlines`, `POST /api/deadlines/{id}/complete`, `POST /api/deadlines/{id}/cancel` | контрольные сроки | FR-06 |
| `GET/POST /api/persons`, `GET /api/persons/{id}`, `GET /api/persons/{id}/cases` | физические лица | FR-05, FR-23 |
| `POST /api/evidences`, `GET /api/evidences/{id}`, `POST /api/evidences/{id}/files`, `GET /api/evidences/files/{fileId}` | доказательства и файлы | FR-07, FR-10 |
| `POST /api/evidences/{id}/transfers`, `POST /api/evidences/{id}/admissibility`, `POST /api/evidences/{id}/loss`, `GET /api/evidences/{id}/history` | передача, допуск, утеря, история | FR-08, FR-09, FR-11 |
| `GET /api/cases/{id}/evidence` | доказательства дела | — |
| `GET /api/prosecutors`, `GET/PUT /api/prosecutors/{employeeId}/profile` | профили прокуроров | FR-12 |
| `GET /api/cases/{id}/prosecutor-candidates`, `POST /api/cases/{id}/prosecutor`, `GET /api/cases/{id}/prosecutor/history` | рекомендация, назначение, история | FR-13, FR-14 |
| `GET /api/hearings`, `POST /api/hearings`, `GET /api/hearings/{id}` | календарь и карточка | FR-15, FR-16 |
| `POST /api/hearings/{id}/reschedule`, `POST /api/hearings/{id}/cancel`, `POST /api/hearings/{id}/result` | перенос, отмена, итог | FR-16, FR-18 |
| `PUT /api/hearings/{id}/attendance/{participantId}` | явка участника | FR-17 |
| `POST /api/hearings/{id}/documents`, `GET /api/hearings/documents/{documentId}` | документы заседания | FR-18 |
| `GET /api/cases/{caseId}/hearings` | заседания дела | — |
| `GET/POST /api/cases/{caseId}/verdict` | приговор | FR-19 |
| `GET /api/cases/{caseId}/archive` | архивная запись дела; создаётся функцией `fn_record_verdict` вместе с приговором | FR-19 |
| `GET /api/archive` | поиск по архиву | FR-20 |
| `GET /api/statistics` | статистика по судьям | FR-21 |
| `GET /api/notifications`, `PATCH /api/notifications/{id}/read` | уведомления о заседаниях | FR-17 |
| `GET /api/notifications/stream` | поток SSE | FR-17 |
| `GET /api/notifications/unread-count` | число непрочитанных | FR-17 |
| `GET /api/alerts`, `PATCH /api/alerts/{id}/read` | уведомления о сроках и хранении | FR-06, FR-11 |
| `GET /api/audit`, `GET /api/audit/object` | журнал аудита | FR-22 |

Четыре адреса уведомлений и явки — из «Приложения Б» отчёта этапа 1. Контроллеры принимают объекты из `dto` и возвращают их же: новых объектов между слоями не появляется.

### Безопасность страниц и API

- Статика, Swagger UI и описание API открыты; остальное требует входа.
- Сессия — обычная сессия Spring Security. `POST /api/auth/login` после проверки пароля сохраняет идентификатор сотрудника в сессии.
- Роли пересобираются из базы на каждый запрос (FR-02).
- CSRF-токен лежит в cookie `XSRF-TOKEN`, JavaScript и Swagger UI отправляют его заголовком `X-XSRF-TOKEN`.

### Уведомления в реальном времени

Механизм из «Приложения Б»: PostgreSQL `LISTEN / NOTIFY` и SSE, без брокера сообщений.

| Компонент | Задача |
|---|---|
| `NotificationSignalRepository` | `pg_notify` с идентификатором записи внутри транзакции записи |
| `NotificationListener` | выделенное долгоживущее соединение, `LISTEN presumption_notifications`; по сигналу читает адресата и передаёт событие в его SSE-соединения; после обрыва открывает соединение заново |
| `NotificationController.stream` | `GET /api/notifications/stream`, `SseEmitter` на сотрудника |
| `SseEmitterRegistry` | хранит открытые потоки и шлёт комментарий-«пинг» каждые 30 секунд; оборванное соединение забывается и не мешает рассылке по остальным |

Потеря сигнала не теряет уведомление: запись остаётся в `user_notification`, и после переподключения браузер читает список заново через `GET /api/notifications?unread=true`.

### Обработка ошибок

`ApiExceptionHandler` превращает исключения в JSON с кодом, сообщением для пользователя и идентификатором ошибки. Технические сведения — в журнал сервера (NFR-09).

| Исключение | Код HTTP |
|---|---|
| `BusinessRuleException` | 422 |
| `ConflictException` | 409 |
| `ForbiddenException` | 403 |
| `NotFoundException` | 404 |
| `ValidationException`, ошибка проверки полей | 400 |
| `UnauthenticatedException` | 401 |
| метод не поддерживается адресом | 405 |
| адрес не найден | 404 |
| файл слишком большой | 413 |
| непредвиденная ошибка | 500 |

## 10. Порядок работ и разделение

| Фаза | Что | Оценка |
|---|---|---|
| 1 | Миграции | 1 день |
| 2 | Уровень хранения | 3 – 4 дня |
| 3 | Уровень бизнес-логики | 4 – 5 дней |
| 4 | Диаграмма классов | 1 – 2 дня |
| 5 | Отчёт | 1 – 2 дня |

Фаза 1 общая. После неё работа делится на две независимые части — договориться об именах `Command` и `Result`.

| Кто | Что |
|---|---|
| **Павел** | фаза 1 целиком; инфраструктура: `DataSourceConfig`, `security`, `@WithEmployee`; `AuthService`, `AccountService`; модули «Дела», «Лица», «Сроки», «Уведомления», «Аудит», «Статистика»; `uml/architecture.puml` |
| **Игорь** | модули «Прокуроры», «Доказательства и файлы», «Заседания», «Приговор и архив»; `job`; `uml/domain-*.puml`, `uml/prosecutor-assignment.puml` |

Тесты и разделы отчёта — по своим модулям.

### Порядок внутри каждой части

1. Сущности и репозитории модуля.
2. Репозитории с вызовами функций этапа 2 (если есть в модуле) и интеграционный тест на них.
3. Сервис и его интеграционный тест.
4. Следующий модуль.

Модуль считается готовым, когда его тест зелёный.

## 11. Чек-лист этапа 3

**Уровень хранения**

- [x] Миграции создают схему этапа 2 с нуля на пустой базе.
- [x] Базовые объекты совпадают с отчётом этапа 2; всё добавленное перечислено в разделе 12.
- [x] Шесть функций и процедура вызываются приложением; заменяющих запросов нет.
- [x] Таблицы функций и триггеров в JPA только читаются.
- [x] Расписание защищают ограничения `EXCLUDE` на `btree_gist`, как в отчёте этапа 2.
- [x] Сущности совпадают со схемой (`ddl-auto: validate`).
- [x] В `audit_log` записывается сотрудник, выполнивший операцию.

**Уровень бизнес-логики**

- [x] У каждой операции есть объект запроса и объект ответа.
- [x] Сценарии реализованы и покрыты тестами.
- [x] Проверка роли и права на объект работает для каждой операции.
- [x] NFR-06: два параллельных запроса дают один успех и один конфликт.
- [x] NFR-05: при конфликте заседания не создаётся ничего — ни заседания, ни уведомлений.
- [x] FR-23: в коде нет признака виновности; приговор не меняет процессуальный статус.
- [x] FR-09, FR-11, FR-18 и FR-20 работают на объектах расширений.

**Артефакты**

- [x] `./gradlew build` зелёный: 84 теста (72 интеграционных и 12 юнит-тестов); на конец этапа 3 было 74, остальные добавлены на этапе 4.
- [x] У всех открытых методов есть комментарий (334 из 334).
- [x] Swagger UI открывается, у каждой из 70 операций есть краткое описание.
- [x] Диаграммы классов отрисованы и совпадают с кодом (`uml/check_names.py` — все шесть файлов проходят).
- [x] Отчёт по структуре раздела 6.6: DOCX и PDF, 36 страниц.
- [x] Раздел «Уточнения» в отчёте перечисляет отступления от отчётов этапов 1 и 2.

## 12. Решения, отступления и добавки

### Решено: вопросы, не определённые в отчётах

Эти пункты в отчётах не определены или определены двусмысленно. Решения зафиксированы в разделе 2.4 отчёта этапа 3.

1. **Сборка.** Gradle вместо Maven из отчёта этапа 1. Влияет только на файлы сборки.
2. **Явка.** Отчёт этапа 2 хранит статус явки в `hearing_participants`. «Приложение Б» приводит отдельную таблицу `hearing_attendance` как пример. Статус оставлен в `hearing_participants`, добавлены `response_at` и `updated_by` (миграция 006).
3. **Уведомления.** Таблиц две. `notifications` — этап 2: сроки и уведомления лицам. `user_notification` — «Приложение Б»: уведомления сотрудникам о заседаниях. Они разнесены по адресам: `/api/notifications` и `/api/alerts`.
4. **Кто архивирует (FR-19).** «Уполномоченный пользователь». Архивирование выполняет функция этапа 2 `fn_record_verdict` вместе с регистрацией итогового приговора — так записано в разделе 8 отчёта этапа 2; отдельной операции нет, архивную запись подписывает судья.
5. **Матрица доступа.** Зафиксирована (шаг 3 фазы 3). Право менять допуск доказательства (FR-09) — следователь, сотрудник хранения и администратор; фиксировать результат заседания (FR-18) — судья и секретарь суда; документы заседания — те же роли и администратор.
6. **Участники заседания в `fn_plan_hearing`.** Лица дела, у которых процессуальная роль действует на дату заседания.
7. **Доступ к архиву и приговору.** Поиск по архиву отдаёт только дела, которые сотрудник вправе читать; приговор и архивная запись читаются при том же праве, что и карточка дела (FR-19, FR-20: «в пределах полномочий пользователя»).
8. **Журнал аудита (NFR-12).** Администратор видит весь журнал, остальные — только свои действия.

### Уже решено: расширения под требования этапа 1

FR-09, FR-11, FR-18 и FR-20 в модели этапа 2 нечем реализовать, поэтому модель дополнена. Дизайн — в фазе 1, раздел «Расширения под требования этапа 1».

| FR | Решение |
|---|---|
| FR-09 | основание лежит в колонке `evidences.admissibility_reason`; триггер аудита сам сохраняет старые и новые значения |
| FR-11 | утеря — колонки `lost_at`, `loss_note`, `loss_registered_by`; уведомление о сроке хранения — в `notifications` со ссылкой `evidence_id` |
| FR-18 | таблица `hearing_documents` по образцу `evidence_files` |
| FR-20 | у `fn_search_archive` два необязательных параметра — минимальный и максимальный срок наказания |

Из них только FR-20 меняет объект отчёта этапа 2; остальные — чистые добавления. И то и другое попадает в раздел «Уточнения» отчёта этапа 3.

### Добавлено сверх отчётов

Это не противоречит отчётам, но в них не описано. Всё перечислено в разделе 2.5 отчёта этапа 3.

- Отступления по решению команды: Gradle вместо Maven; схема накатывается миграциями Liquibase, а не четырьмя скриптами из раздела 5 отчёта этапа 2.
- Три таблицы сверх 26: `user_notification` и `hearing_history` («Приложение Б»), `hearing_documents` (FR-18).
- Колонки и индекс расширений: `admissibility_reason`, `lost_at`, `loss_note`, `loss_registered_by` в `evidences`; `evidence_id` в `notifications`; `idx_notifications_evidence`.
- Функция `fn_search_archive` дополнена двумя необязательными параметрами и колонкой результата (FR-20).
- Две колонки в `hearing_participants`: `response_at` и `updated_by`.
- Последовательность `archive_number_seq`: в отчёте этапа 2 не сказано, кто формирует архивный номер.
- Триггер `trg_audit_protect`, запрещающий изменять `audit_log` (NFR-12). В списке триггеров отчёта этапа 2 его нет; без него требование неизменяемости журнала держится только на коде приложения.
- Настройка соединения `app.employee_id`, через которую триггеры узнают сотрудника (FR-22).
- Changeset `0009-hearing-schedule`: те же ограничения расписания, что в `001-schema.sql`, — для баз, созданных до их переноса в схему.
- Адресаты `user_notification` — сотрудники (судья, секретарь, следователь, действующий прокурор). В «Приложении Б» адресаты — «участники заседания», но в модели этапа 2 участники заседаний — лица без учётных записей, войти в систему они не могут.
- Процедура по FR-06 создаёт на один срок два уведомления — напоминание и просрочку, каждое один раз. Так прочтено «без повторной отправки по тому же сроку» из раздела 8 отчёта этапа 2.

## 13. Журнал реализации

### Что сделано

| Слой | Объём | Где |
|---|---|---|
| Миграции | 9 SQL-файлов, около 1400 строк: 26 таблиц отчёта, 15 индексов, 14 триггеров, 6 функций, процедура, представление, справочники, демо-сцена, расширения | `src/main/resources/db/changelog` |
| Модель | 29 JPA-сущностей (26 таблиц отчёта и 3 добавленные), 10 enum с конвертерами | `domain` |
| Доступ к данным | 29 репозиториев Spring Data, 7 интерфейсов в `dbfn` (вызов 6 функций и процедуры, сигнал `pg_notify`), перевод ошибок СУБД | `repository`, `dbfn` |
| Бизнес-логика | 14 сервисов, 3 маппера, 3 политики, 2 фоновые задачи | `service`, `job` |
| Доступ | вход, сессия с ролями из базы, CSRF, проброс актёра в соединения | `security`, `config` |
| Представление | 70 REST-операций со Swagger-описанием, обработка ошибок; 12 страниц интерфейса на HTML, CSS и JavaScript (около 4 600 строк) | `controller`, `exception`, `static` |
| Диаграммы и отчёт | 6 диаграмм PlantUML из кода, сценарии сборки и сверки имён; отчёт на 36 страниц (DOCX, PDF) | `uml`, `docs` |
| Реальное время | слушатель `LISTEN`, реестр SSE | `realtime` |
| Тесты | 72 интеграционных и 12 юнит-тестов | `src/test` |
| Демо-сценарий | обход всех 70 операций API: 178 шагов, 45 намеренных отказов | `docs/Демо-сценарий.md`, `docs/demo-flow.sh` |

### Как проверялось

- `./gradlew build` — 84 теста (72 интеграционных и 12 юнит-тестов), все проходят.
- Интеграционные тесты идут на настоящем PostgreSQL: ограничения этапа 2 проверяются в том числе прямым SQL в обход приложения.
- Собранный JAR запускался в демонстрационном режиме рядом с временной базой. Настоящими HTTP-запросами выполнено 24 проверки: страница входа, Swagger UI, описание API (70 операций, у всех есть описание), отказ без CSRF (403), отказ без входа (401), неверный пароль (401), вход секретарём суда, планирование заседания через `fn_plan_hearing` (участники скопированы, событие пришло в открытый SSE-поток), приговор с документом через `fn_record_verdict` (архивная запись подписана судьёй, дело в архиве, история статусов полная), повторный приговор (422), отсутствующий метод (405), поиск по архиву, заседание на время занятого судьи — отказ ограничением `EXCLUDE`.
- Демо-сценарий `docs/demo-flow.sh` — на собранном JAR и пустой базе: 178 проверок, все 70 операций API (201 запрос). Одно дело доведено от регистрации до архива; 45 запросов намеренно ошибочны и получают ожидаемые коды 400, 401, 403, 404, 405, 409, 422. Проверены событие в уже открытом потоке SSE, новая роль без повторного входа и сессия заблокированного сотрудника. После исправлений этапа 4 прогнан заново — 178 из 178.
- Интерфейс этапа 4 — в браузере 1280 × 720 по ролям: одно дело проведено от регистрации до архива действиями пяти сотрудников (раздел 9). Затем порядок показа `docs/Демо-интерфейс.md` репетирован на свежей демонстрационной базе от начала до конца: девять шагов семью сотрудниками и каждая строка таблицы отказов. Нагрузочная проба: 60 одновременных запросов (в шесть раз больше пула соединений) и 24 потока уведомлений, затем 42 загрузки страниц подряд — все ответы успешны, пул не исчерпан, утечек соединений нет, журнал приложения без ошибок.
- Путь обновления для базы ранней версии проекта: повторный запуск миграций снимает прежний триггер расписания и добавляет ограничения `EXCLUDE`; changeset 0009 выполняется повторно без ошибок.

### Что пришлось уточнить по сравнению с планом

Всё, что план обещал, реализовано. Ниже — отличия в деталях и находки, сделанные по ходу.

**Отличия Spring Boot 4 и Spring Framework 7 от привычных третьих версий.** Все они проверены сборкой и тестами:

- стартер называется `spring-boot-starter-webmvc`; для тестов веб-слоя есть `spring-boot-starter-webmvc-test`;
- Liquibase подключается модулем `spring-boot-liquibase`, а не приходит с `data-jpa`;
- стартера `spring-boot-starter-aop` нет — для аспектов хватает `org.aspectj:aspectjweaver`;
- Boot 4 работает на Jackson 3: его Kotlin-модуль подключается явно — `tools.jackson.module:jackson-module-kotlin`;
- у артефактов Testcontainers 2.x имена с префиксом: `testcontainers-postgresql`, `testcontainers-junit-jupiter`;
- аннотация `@Procedure` лежит в `org.springframework.data.jpa.repository.query`;
- в `SecurityContextRepository` абстрактный метод — `loadContext(HttpRequestResponseHolder)`, а не `loadDeferredContext`;
- у `DelegatingDataSource` метод называется `obtainTargetDataSource()`;
- параметры у `@ConditionalOnProperty` и у Kotlin-обёрток MockMvc принимают массивы и именованные аргументы.

**Находки, которые дали тесты и настоящий запуск:**

1. *Liquibase и контексты.* Без явно заданного контекста Liquibase выполняет все changeset, включая демонстрационные данные с `context: demo`. Поэтому в настройках задан контекст `default`, а демо-режим добавляет `demo`. Поймал `ApplicationIT`.
2. *Срез аспекта перевода ошибок.* Срез `within(тип *)` означает «внутри класса Service», а не «внутри классов с аннотацией». Исправлен на `@within(org.springframework.stereotype.Service)`.
3. *Порядок CSRF-фильтра.* Фильтр, выдающий cookie с токеном, стоял перед `CsrfFilter` — в этот момент токена ещё не было, и cookie не приходил. Переставлен после.
4. *Цикл «соединение → актёр → соединение».* Актёр для триггеров берётся из контекста безопасности, а тот при первом обращении за запрос читается из базы и сам берёт соединение. На первом же запросе с сессией это исчерпывало пул. Добавлена защита от повторного входа: соединение, нужное самому поиску актёра, открывается без привязки. Виден только через настоящий HTTP-запрос; нашли благодаря определению утечек Hikari.
5. *Автор контрольного срока.* При создании срока не заполнялся автор строки, и база отклоняла вставку по внешнему ключу.
6. *Календарь с пустыми границами периода.* PostgreSQL не может определить тип пустого параметра-даты в тексте запроса. Пустые границы заменяются широким интервалом.
7. *Представление `v_person_case_status`.* Возвращало только название роли; добавлен столбец `procedural_role_code`, чтобы интерфейс работал с кодами справочника.
8. *Обрыв соединения клиентом.* Закрытие вкладки с SSE-потоком попадало в журнал как внутренняя ошибка сервера. Теперь это отладочная запись.
9. *Две функции этапа 2 были пропущены.* При подготовке отчёта сверка с разделом 8 отчёта этапа 2 показала, что `fn_plan_hearing` и `fn_record_verdict` не переносились: их работу делали сервисы. Это нарушало главное требование этапа. Обе функции добавлены в `003-functions.sql` по описанию отчёта, сервисы переведены на них, отдельная операция архивирования убрана — функция архивирует дело вместе с приговором.
10. *Расписание.* Ранняя версия проекта проверяла расписание триггером `fn_check_hearing` с рекомендательными блокировками, хотя отчёт этапа 2 задаёт ограничения `EXCLUDE USING gist`. Возвращены ограничения; триггер и блокировки убраны. Ошибка `23P01` переведена в понятный текст по имени ограничения.
11. *Доступ к архиву и приговору.* Поиск по архиву отдавал все дела любому сотруднику. Теперь результаты фильтруются правом на чтение дела, как требует FR-19 («в пределах полномочий пользователя»).
12. *Неподдерживаемый метод.* Запрос методом, которого у адреса нет, возвращал 500. Добавлены ответы 405, 404 для неизвестного адреса и 400 для нечитаемого параметра.
13. *Список дел лица и доступ.* `GET /api/persons/{id}/cases` отдавал дела лица любому вошедшему сотруднику: карточку чужого дела следователь не получал, а номер дела и процессуальную роль лица узнавал. Теперь отдаются только дела, которые сотрудник вправе читать (FR-23 вместе с NFR-03). Тест — `CaseIT.personCaseStatusHidesCasesTheEmployeeMayNotRead`. Нашёл демо-сценарий, когда проверял отказы по чужому делу.
14. *Журнал аудита без данных о создании.* Триггер `fn_audit_row` для INSERT сохранял только идентификатор строки: колонка `new_data` оставалась пустой, и было видно, что объект создан, но не что именно. Исправлено в `003-functions.sql`; changeset перепроигрывается при старте (`runOnChange`), поэтому исправление действует и на существующих базах. Дополнен `AuditIT`. Нашлось в истории изменений доказательства на странице.
15. *Взаимная блокировка пула соединений.* Защита из находки 4 закрывала бесконечную рекурсию, но оставляла ожидание: `ActorAwareDataSource` искал сотрудника, уже держа соединение, а поиск сам берёт соединение. Десять одновременных запросов держали по соединению и ждали ещё по одному; через 30 секунд каждый получал отказ, а удержанное соединение терялось — пул оставался без соединений, и приложение переставало отвечать до перезапуска. Теперь сотрудник определяется до заимствования соединения, а при ошибке соединение возвращается в пул. Тесты — `ActorAwareDataSourceTest` (два из трёх падают на прежнем коде); включено определение утечек Hikari (60 секунд). Нашлось, когда страницы открыли в браузере: каждая посылает несколько запросов сразу, а в Swagger-проверках запросы шли по одному.
16. *Пульс SSE.* Рассылка «пинга» прерывалась на первом же оборванном соединении, а попытка закрыть уже закрытый контейнером запрос попадала в журнал как ошибка запланированной задачи. Теперь оборванное соединение забывается, рассылка идёт дальше, журнал чист.
17. *Выключенные залы.* Список залов возвращал только активные, и включить обратно выключенный зал из интерфейса было нечем. У `GET /api/courtrooms` появился необязательный параметр `includeInactive`. Тест — `DictionaryIT`.
18. *README обещал несуществующий адрес.* В таблице REST API был указан `PATCH /api/persons/{id}`, которого в приложении никогда не было. Таблица исправлена; изменение данных лица в интерфейс не добавлялось — отчёты его не требуют.
19. *Журнал действий печатал идентификаторы.* В записи журнала ссылки на другие таблицы хранятся идентификаторами, и страница показывала их как есть: «Статус (id): 5 → 6», «Судья (id): 5». Теперь `GET /api/dictionaries` отдаёт идентификаторы строк справочников, страницы журнала и истории доказательства собирают по ним названия сотрудников, дел и справочников и показывают «Стадия дела: Судебное рассмотрение → Завершено». Служебные колонки времени создания и изменения строки и главный ключ самой записи в изменениях не показываются, путь к документу заменён словами «файл приложен». Тест — `DictionaryIT.dictionaryItemsCarryTheIdsOfTheirRows`. Нашлось на репетиции показа по `docs/Демо-интерфейс.md`.
20. *История объекта с пропусками у сотрудника без прав администратора.* Сервис журнала отбирал страницу по объекту, а чужие записи выкидывал уже после разбиения на страницы: страница выходила с пропусками или пустой, а счётчик «всего» считал и чужие записи. Держатель доказательства видел в его истории «Записей нет», хотя записи были — просто сделанные другим сотрудником. Теперь запрос истории объекта сразу ограничен текущим сотрудником, а страница честно пишет, что сотрудник видит только свои действия. Тест — `AuditIT.objectHistoryOfAnEmployeeHoldsOnlyTheirOwnEntriesAndCountsThem` (падает на прежнем коде). Заодно тест `auditEntriesCannotBeChangedOrDeletedEvenBySql` перестал зависеть от порядка тестов: он сам создаёт запись в журнале.
21. *Мелочи с репетиции показа.* Показатель «Уведомления» на рабочем столе брал число значка, а значок считает уведомления и напоминания вместе — рядом лежало «Уведомлений нет»; теперь каждый показатель считается по своему списку. Тип контрольного срока показывался кодом (`expertise`): в таблице сроков — русские названия, в форме — список из пяти типов и «Другой тип…». Повторное название зала давало общий ответ базы «Запись с такими значениями уже существует» — теперь «Зал с таким названием уже существует», как у подразделений (тест — `DictionaryIT.duplicateCourtroomNameIsRefusedWithTheNameOfTheRoom`). Напоминание об утери получало две точки, если описание доказательства заканчивалось точкой. Кнопка «Закрыть роль» предлагалась и для роли, у которой дата окончания уже стоит, хотя сервер отвечает на повторное закрытие «Роль уже закрыта»: теперь кнопка есть только у роли без даты окончания, а закрытая сегодня роль подписана «Действует до <даты>» — дата окончания включительна.
22. *Кнопка «Сбросить» в фильтрах не работала.* На страницах дел, архива и журнала кнопка лежала в форме с идентификатором `reset`: элемент с таким идентификатором внутри формы перекрывает у формы метод `reset()`, обработчик падал на первой же строке, и фильтры не сбрасывались. Кнопка переименована в `reset-filters`, а поля очищает общая функция `clearForm`: сам метод `reset()` и не годился бы — он возвращает значения из разметки, то есть фильтры, с которыми страница была открыта. Заодно в журнале при возврате к «— все —» очищается номер объекта, а показатели непрочитанных на рабочем столе пересчитываются после прочтения — раньше число оставалось прежним, пока страницу не перезагрузишь. Нашлось на приёмочном прогоне по `docs/Демо-интерфейс.md`, когда фильтр журнала по сотруднику «не применялся».

**Отличия в структуре от плана:**

- Репозитории только для чтения наследуют `CrudRepository`, а не `Repository`: иначе у них нет `findById`. Методов изменения в коде никто не вызывает.
- Объекты передачи данных называются `…Request`, `…View`, `…Response`, а не `…Command` / `…Result`.
- Появились не запланированные планом `DictionaryService` (справочники), мапперы представлений и пакет `realtime`; обе фоновые задачи собраны в один класс `SystemJobs`.
- Уведомления двух видов разнесены по адресам: о заседаниях — `/api/notifications`, о сроках и хранении — `/api/alerts`. Так не приходится различать по адресу, к какой таблице относится идентификатор.
- Добавлены адреса, которых в плане не было: `/api/notifications/unread-count`, `/api/auth/password`, `/api/employees`, `/api/dictionaries`, `/api/courtrooms`, `/api/departments`, `/api/cases/{caseId}/evidence`.
- Проверка даты приговора продублирована в сервисе: Bean Validation работает только на входе REST, а сервис вызывают ещё и тесты с задачами.

### Что осталось по этапу 3

Ничего: все пять требований выполнены. Перед сдачей стоит самостоятельно открыть `docs/Отчет_этап_3_Presumption.docx` в Word и обновить поля (Word предложит это при открытии) — номера страниц в содержании пересчитаются под его вёрстку.

Этап 4: страницы интерфейса готовы (раздел 9). Дальше — нагрузочный тест NFR-08, резервное копирование NFR-11, развёртывание NFR-01, итоговый отчёт и презентация.

