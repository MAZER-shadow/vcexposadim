-- ============================================================================
-- Presumption: большое наполнение базы для упражнений с интерфейсом (контекст playground).
--
-- Выполняется только с контекстом playground; профиль playground включает его вместе
-- с demo. Демонстрационную сцену 007 не меняет: здесь другие сотрудники, залы, лица и
-- дела, поэтому показ по docs/Демо-интерфейс.md в профиле demo остаётся прежним.
--
-- Правила те же, что в 007: дело регистрируется в статусе registered и проходит стадии
-- по правилам триггера; назначения прокуроров, будущие заседания и приговоры выполняют
-- функции этапа 2, напоминания по срокам — её процедура. Слоты расписания пронумерованы
-- заранее и раздаются по одному, поэтому ограничения расписания выполнены по построению.
--
-- Данные привязаны к текущей дате: прошедшие заседания — за последние 60 дней, будущие —
-- на ближайшие 45 дней по будням; часть сроков просрочена, часть на подходе.
--
-- Объёмы заданы переменными в начале блока. Файл выполняется целиком (splitStatements: false).
-- Changeset выполняется один раз: после изменения этого файла базу нужно пересоздать.
-- ============================================================================
DO $pg$
DECLARE
    -- Объёмы наполнения
    v_cases          integer := 1000;   -- дел
    v_investigators  integer := 40;     -- следователи: по 25 дел на каждого
    v_prosecutors    integer := 30;
    v_prosecutor_max integer := 40;     -- лимит активных дел у прокурора этого наполнения
    v_heads          integer := 5;      -- прокурорские руководители
    v_judges         integer := 10;
    v_clerks         integer := 10;     -- секретари суда
    v_officers       integer := 10;     -- сотрудники хранения доказательств
    v_admins         integer := 3;
    v_persons        integer := 3200;   -- лица
    v_rooms          integer := 6;      -- залы суда, последний выключен

    -- Хеш пароля demo — тем же кодировщиком, что в приложении (BCryptPasswordEncoder);
    -- у всех сотрудников этого наполнения пароль demo
    v_hash           varchar(255) := '$2a$10$ybiXawYP4S9udAQxbqEnleQge1AtakAXy7XGjKDXSrH7FR.2ND2se';

    -- Фамилии, имена и отчества для генерации людей
    v_surnames       text[] := string_to_array('Абрамов Александров Андреев Артемьев Афанасьев Баранов Белов Беляев Борисов Быков Васильев Виноградов Вишневский Власов Гаврилов Герасимов Григорьев Гусев Данилов Демидов Дмитриев Дьяков Егоров Ефимов Жуков Захаров Зуев Ильин Казаков Калинин Карпов Киселев Комаров Королев Костин Котов Краснов Крылов Кузьмин Логинов Макаров Максимов Марков Медведев Миронов Михайлов Никифоров Николаев Новиков Осипов Павлов Петухов Поляков Прохоров Романов Савельев Селиванов Соболев Степанов Тарасов Тихонов Трофимов Федоров Фролов Харитонов Цветков Чернов Шестаков Щербаков Юдин Яковлев Яшин', ' ');
    v_names_m        text[] := string_to_array('Александр Алексей Андрей Антон Артем Борис Виктор Владимир Дмитрий Егор Илья Кирилл Максим Михаил Николай Олег Павел Петр Роман Сергей Степан Тимур Федор Юрий Игорь Денис', ' ');
    v_names_f        text[] := string_to_array('Анна Алина Александра Валерия Варвара Виктория Дарья Елена Екатерина Ирина Ксения Мария Наталья Ольга Полина Светлана Софья Таисия Татьяна Юлия', ' ');
    v_patr_m         text[] := string_to_array('Александрович Алексеевич Андреевич Борисович Викторович Владимирович Дмитриевич Егорович Ильич Кириллович Максимович Михайлович Николаевич Олегович Павлович Петрович Романович Сергеевич Степанович Федорович Юрьевич Игоревич Денисович Аркадьевич', ' ');
    v_patr_f         text[] := string_to_array('Александровна Алексеевна Андреевна Борисовна Викторовна Владимировна Дмитриевна Егоровна Ильинична Кирилловна Максимовна Михайловна Николаевна Олеговна Павловна Петровна Романовна Сергеевна Степановна Федоровна Юрьевна Игоревна Денисовна Аркадьевна', ' ');

    v_categories     text[] := ARRAY['THEFT', 'FRAUD', 'VIOLENCE'];

    v_today          date;
    v_past_slots     integer;
    v_future_slots   integer;
    v_all_slots      integer;
    v_first_past     integer;      -- первые заседания дел, прошедшие
    v_first_future   integer;      -- первые заседания дел, будущие
    v_other_past     integer;      -- прочие заседания дел, прошедшие
    v_other_future   integer;      -- прочие заседания дел, будущие
    v_step_past      integer;      -- шаг слота для первого заседания, прошедшие
    v_step_future    integer;      -- шаг слота для первого заседания, будущие
    v_now            timestamptz;
    v_future_base    integer;
    v_head           bigint;
    v_planned        integer;
    v_started        timestamptz := clock_timestamp();
    v_row            record;
BEGIN
    -- Часовой пояс сессии: даты, рабочие дни и время заседаний — московские.
    PERFORM set_config('TimeZone', 'Europe/Moscow', true);
    PERFORM setseed(0.42);
    v_today := CURRENT_DATE;
    v_now := now();

    -- ------------------------------------------------------------------------
    -- 1. Сотрудники: по роли на группу, логины вида inv-01, pro-01, judge-01.
    --    Каждый тридцатый заблокирован; есть однофамильцы и тёзки.
    -- ------------------------------------------------------------------------
    CREATE TEMP TABLE pla_staff ON COMMIT DROP AS
    SELECT k.prefix, n, k.role_code, k.dept_type, k.seed,
           1 + (n * 7 + k.seed) % cardinality(v_surnames) AS s,
           1 + (n * 11) % cardinality(v_names_m) AS i,
           1 + (n * 13) % cardinality(v_patr_m) AS j,
           (n + k.seed) % 2 = 1 AS female
      FROM (VALUES
            ('inv', v_investigators, 'INVESTIGATOR', 'investigation', 0),
            ('pro', v_prosecutors, 'PROSECUTOR', 'prosecution', 1),
            ('head', v_heads, 'PROSECUTOR_HEAD', 'prosecution', 2),
            ('judge', v_judges, 'JUDGE', 'court', 3),
            ('clerk', v_clerks, 'COURT_CLERK', 'court', 4),
            ('ev', v_officers, 'EVIDENCE_OFFICER', 'evidence', 5),
            ('adm2', v_admins, 'ADMIN', 'administration', 6)
           ) k(prefix, cnt, role_code, dept_type, seed)
      CROSS JOIN LATERAL generate_series(1, k.cnt) n;

    INSERT INTO employees (login, password_hash, last_name, first_name, middle_name, email,
                           department_id, is_active, created_at)
    SELECT x.prefix || '-' || lpad(x.n::text, 2, '0'),
           v_hash,
           CASE WHEN NOT x.female THEN v_surnames[x.s]
                WHEN v_surnames[x.s] ~ 'ский$' THEN left(v_surnames[x.s], -2) || 'ая'
                ELSE v_surnames[x.s] || 'а' END,
           CASE WHEN x.female THEN v_names_f[1 + (x.n * 11) % cardinality(v_names_f)] ELSE v_names_m[x.i] END,
           CASE WHEN x.n % 9 = 0 THEN NULL
                WHEN x.female THEN v_patr_f[x.j] ELSE v_patr_m[x.j] END,
           x.prefix || '-' || lpad(x.n::text, 2, '0') || '@example.test',
           d.department_id,
           (x.n * 11 + x.seed) % 30 <> 0,
           now() - make_interval(days => (x.n * 17 + x.seed) % 700)
      FROM pla_staff x
      JOIN departments d ON d.department_type = x.dept_type;

    INSERT INTO employee_roles (employee_id, role_id)
    SELECT e.employee_id, r.role_id
      FROM pla_staff x
      JOIN employees e ON e.login = x.prefix || '-' || lpad(x.n::text, 2, '0')
      JOIN roles r ON r.code = x.role_code;

    -- Прокуроры: профиль, лимит нагрузки и одна-две специализации
    INSERT INTO prosecutor_profiles (employee_id, max_active_cases, is_available, specialization_note)
    SELECT e.employee_id, v_prosecutor_max, e.is_active,
           (ARRAY['Дела общей направленности', 'Экономические преступления',
                  'Дела о преступлениях против личности'])[1 + (s.n - 1) % 3]
      FROM pla_staff s
      JOIN employees e ON e.login = 'pro-' || lpad(s.n::text, 2, '0')
     WHERE s.prefix = 'pro';

    INSERT INTO prosecutor_categories (employee_id, category_id)
    SELECT e.employee_id, c.category_id
      FROM pla_staff s
      JOIN employees e ON e.login = 'pro-' || lpad(s.n::text, 2, '0')
      CROSS JOIN LATERAL (
            SELECT v_categories[1 + (s.n - 1) % 3] AS code
            UNION ALL
            SELECT v_categories[1 + s.n % 3] WHERE s.n % 2 = 0
      ) pc
      JOIN case_categories c ON c.code = pc.code
     WHERE s.prefix = 'pro';

    -- ------------------------------------------------------------------------
    -- 2. Залы суда этого наполнения; последний выключен, чтобы было что включить.
    --    Зал с уже занятым названием (его могла создать работа в интерфейсе до
    --    наката) пропускается и в расписании не участвует: в его слотах могут лежать
    --    прежние заседания. Расписание строится только по залам из pla_room.
    -- ------------------------------------------------------------------------
    CREATE TEMP TABLE pla_room ON COMMIT DROP AS
    WITH ins AS (
        INSERT INTO courtrooms (name, location, capacity, is_active)
        SELECT 'Зал № ' || (300 + n)::text,
               'Корпус ' || (1 + n % 2) || ', этаж ' || (1 + n % 3),
               12 + (n * 7) % 29,
               n <> v_rooms
          FROM generate_series(1, v_rooms) n
        ON CONFLICT (name) DO NOTHING
        RETURNING courtroom_id, is_active, substring(name from '([0-9]+)$')::int - 300 AS room_no
    )
    SELECT courtroom_id, is_active, room_no FROM ins;

    -- ------------------------------------------------------------------------
    -- 3. Лица. Почта служит ключом, по которому план участников находит человека.
    -- ------------------------------------------------------------------------
    INSERT INTO persons (last_name, first_name, middle_name, birth_date, email, phone, created_at)
    SELECT CASE WHEN NOT x.female THEN v_surnames[x.s]
                WHEN v_surnames[x.s] ~ 'ский$' THEN left(v_surnames[x.s], -2) || 'ая'
                ELSE v_surnames[x.s] || 'а' END,
           CASE WHEN x.female THEN v_names_f[1 + (x.n * 11) % cardinality(v_names_f)] ELSE v_names_m[x.i] END,
           CASE WHEN x.n % 9 = 0 THEN NULL
                WHEN x.female THEN v_patr_f[x.j] ELSE v_patr_m[x.j] END,
           v_today - (7000 + (x.n * 37) % 18000),
           'person-' || lpad(x.n::text, 4, '0') || '@example.test',
           CASE WHEN x.n % 5 = 0 THEN NULL ELSE
               '+7-9' || lpad(((x.n * 7) % 900)::text, 3, '0') || '-' || lpad(((x.n * 13) % 900)::text, 3, '0')
               || '-' || lpad(((x.n * 29) % 90 + 10)::text, 2, '0') || '-' || lpad(((x.n * 31) % 90 + 10)::text, 2, '0') END,
           now() - make_interval(days => (x.n * 3) % 600)
      FROM (SELECT n, n % 2 = 0 AS female,
                   1 + (n * 7) % cardinality(v_surnames) AS s,
                   1 + (n * 11) % cardinality(v_names_m) AS i,
                   1 + (n * 13) % cardinality(v_patr_m) AS j
              FROM generate_series(1, v_persons) n) x;

    -- ------------------------------------------------------------------------
    -- 4. План дел: номер, стадия, категория, дата регистрации и следователь.
    --    Каждое двухсотпятидесятое дело большое: много участников, сроков,
    --    доказательств и заседаний — на нём видны страницы вкладок карточки.
    -- ------------------------------------------------------------------------
    CREATE TEMP TABLE pla_case ON COMMIT DROP AS
    SELECT x.n,
           'PL-' || extract(year FROM v_today)::int || '-' || lpad(x.n::text, 4, '0') AS case_number,
           x.stage,
           x.n % 250 = 0 AS big,
           x.category_code,
           CASE x.category_code
                WHEN 'THEFT' THEN (ARRAY['158.1', '158.2'])[1 + x.n % 2]
                WHEN 'FRAUD' THEN (ARRAY['159.2', '159.3'])[1 + x.n % 2]
                ELSE (ARRAY['111.1', '112', '115'])[1 + x.n % 3] END AS article_code,
           v_today - CASE x.stage
                WHEN 5 THEN 150 + (x.n * 37) % 500
                WHEN 4 THEN 120 + (x.n * 37) % 400
                WHEN 3 THEN 90 + (x.n * 37) % 300
                WHEN 2 THEN 15 + (x.n * 37) % 400
                ELSE (x.n * 37) % 10 END AS reg_date,
           'inv-' || lpad((1 + (x.n * 17) % v_investigators)::text, 2, '0') AS investigator,
           CASE x.category_code
                WHEN 'THEFT' THEN (ARRAY['Хищение имущества из складского помещения № ',
                                            'Кража личных вещей из квартиры № ',
                                            'Присвоение чужого имущества в торговом зале № ',
                                            'Грабёж возле здания № '])[1 + x.n % 4]
                WHEN 'FRAUD' THEN (ARRAY['Мошенничество при заключении договора № ',
                                            'Мошенничество с банковскими картами, заявление № ',
                                            'Злоупотребление доверием при займе, расписка № ',
                                            'Мошенничество в сфере информационных технологий, обращение № '])[1 + x.n % 4]
                ELSE (ARRAY['Причинение вреда здоровью в драке возле дома № ',
                            'Побои в бытовом конфликте, обращение № ',
                            'Угроза убийством со стороны соседа, квартира № ',
                            'Причинение тяжкого вреда здоровью при ДТП, адрес № '])[1 + x.n % 4]
                END || (10 + x.n % 90)::text || '.' AS description
      FROM (SELECT n, category_code, r,
                   CASE WHEN n % 250 = 0 THEN 4
                        WHEN r < 4 THEN 1 WHEN r < 48 THEN 2 WHEN r < 60 THEN 3
                        WHEN r < 80 THEN 4 ELSE 5 END AS stage
              FROM (SELECT n,
                           v_categories[1 + (n * 7) % 3] AS category_code,
                           (n * 2654435761::bigint) % 100 AS r
                      FROM generate_series(1, v_cases) n) y) x;

    -- Дела регистрирует следователь: аудит и история статусов подписаны им.
    FOR v_row IN
        SELECT e.employee_id, e.login
          FROM employees e
         WHERE e.login ~ '^inv-[0-9]{2}$'
         ORDER BY e.login
    LOOP
        PERFORM set_config('app.employee_id', v_row.employee_id::text, true);

        INSERT INTO criminal_cases (case_number, registration_date, article_code, category_id, status_id,
                                    investigator_id, department_id, investigation_deadline, limitation_date,
                                    short_description, created_at, updated_at)
        SELECT p.case_number, p.reg_date, p.article_code, c.category_id, s.status_id,
               v_row.employee_id, d.department_id,
               p.reg_date + 60, p.reg_date + make_interval(years => 5), p.description,
               (p.reg_date + time '09:00')::timestamptz, (p.reg_date + time '09:00')::timestamptz
          FROM pla_case p
          JOIN case_categories c ON c.code = p.category_code
          JOIN case_statuses s ON s.code = 'registered'
          JOIN departments d ON d.department_type = 'investigation'
         WHERE p.investigator = v_row.login;

        UPDATE criminal_cases cc
           SET status_id = s.status_id
          FROM case_statuses s, pla_case p
         WHERE cc.case_number = p.case_number AND p.investigator = v_row.login
           AND p.stage >= 2 AND s.code = 'investigation';

        UPDATE criminal_cases cc
           SET status_id = s.status_id
          FROM case_statuses s, pla_case p
         WHERE cc.case_number = p.case_number AND p.investigator = v_row.login
           AND p.stage >= 3 AND s.code = 'transferred_to_court';

        UPDATE criminal_cases cc
           SET status_id = s.status_id
          FROM case_statuses s, pla_case p
         WHERE cc.case_number = p.case_number AND p.investigator = v_row.login
           AND p.stage >= 4 AND s.code = 'hearing';
    END LOOP;

    -- ------------------------------------------------------------------------
    -- 5. Участники дел: обвиняемый (в расследовании — подозреваемый), потерпевший,
    --    один-три свидетеля, иногда ещё одно лицо. Лица с номерами 1–15 встречаются
    --    часто — у них список дел длиннее страницы.
    -- ------------------------------------------------------------------------
    INSERT INTO case_persons (case_id, person_id, procedural_role_id, valid_from, valid_to, note)
    SELECT c.case_id, pe.person_id, pr.procedural_role_id,
           p.reg_date + 1 + (p.n + l.k) % 5,
           CASE WHEN l.role_code = 'witness' AND p.stage >= 3 AND p.n % 17 = 0 THEN p.reg_date + 90 END,
           CASE WHEN l.role_code = 'accused' THEN 'Процессуальный статус указан отдельно от результата суда.' END
      FROM pla_case p
      JOIN criminal_cases c ON c.case_number = p.case_number
      CROSS JOIN LATERAL (
            SELECT 'accused'::varchar AS role_code, g AS k,
                   1 + (p.n * 13 + g * 101) % v_persons AS person_num
               FROM generate_series(1, CASE WHEN p.n % 5 = 0 THEN 2 ELSE 1 END) g
            UNION ALL
            SELECT 'victim', g, 1 + (p.n * 29 + 7 + g * 53) % v_persons
               FROM generate_series(1, CASE WHEN p.n % 7 = 0 THEN 2 ELSE 1 END) g
            UNION ALL
            SELECT 'witness', g,
                   CASE WHEN (p.n + g) % 3 = 0 THEN 1 + (p.n / 3 + g * 5) % 15
                        ELSE 16 + (p.n * 41 + 11 + g * 97) % (v_persons - 15) END
               FROM generate_series(1, CASE WHEN p.big THEN 30 ELSE 1 + p.n % 3 END) g
            UNION ALL
            SELECT 'other', 1, 1 + (p.n * 53 + 5) % v_persons WHERE p.n % 11 = 0
      ) l
      JOIN persons pe ON pe.email = 'person-' || lpad(l.person_num::text, 4, '0') || '@example.test'
      JOIN procedural_roles pr
        ON pr.code = CASE WHEN l.role_code = 'accused' AND p.stage = 2 THEN 'suspect' ELSE l.role_code END
     WHERE p.stage >= 2
    ON CONFLICT DO NOTHING;

    -- ------------------------------------------------------------------------
    -- 6. Доказательства: регистрирует сотрудник хранения, он же первый держатель;
    --    часть передана следователю функцией этапа 2, часть допущена или исключена,
    --    изредка регистрируется утеря.
    -- ------------------------------------------------------------------------
    CREATE TEMP TABLE pla_evidence ON COMMIT DROP AS
    SELECT p.n, p.case_number, p.reg_date, g AS k,
           (ARRAY['document', 'photo', 'digital', 'physical', 'biological'])[1 + (p.n * 3 + g) % 5] AS type_code,
           (ARRAY['Протокол осмотра места происшествия № ',
                   'Фототаблица № ',
                   'Цифровой носитель с записями № ',
                   'Вещественное доказательство № ',
                   'Биологический образец № '])[1 + (p.n * 3 + g) % 5] || g AS description,
           'ev-' || lpad((1 + (p.n / 10 + g) % v_officers)::text, 2, '0') AS officer,
           CASE WHEN (p.n * 3 + g) % 10 < 5 THEN 'under_review'
                WHEN (p.n * 3 + g) % 10 < 8 THEN 'admitted'
                ELSE 'excluded' END::varchar(20) AS admissibility,
           CASE WHEN (p.n * 3 + g) % 10 < 5 THEN NULL
                WHEN (p.n * 3 + g) % 10 < 8 THEN 'Признано допустимым по постановлению следствия'
                ELSE 'Нарушен порядок изъятия и упаковки' END AS reason,
           CASE WHEN (p.n * 3 + g) % 60 = 7 THEN v_today + 1 + g % 3
                ELSE (p.reg_date + 3 + g + make_interval(years => 1 + (p.n + g) % 5))::date END AS expires_on
      FROM pla_case p
      CROSS JOIN LATERAL (
            SELECT g
              FROM generate_series(1, CASE WHEN p.big THEN 30 WHEN p.stage >= 2 THEN 1 + p.n % 3 ELSE 0 END) g
      ) t
     WHERE p.stage >= 2;

    INSERT INTO evidences (case_id, evidence_type_id, description, received_at, registered_by,
                           current_custodian_id, current_location, admissibility_status,
                           admissibility_reason, storage_expires_at, status_updated_at)
    SELECT c.case_id, et.evidence_type_id, x.description,
           (p.reg_date + 3 + x.k + time '10:00')::timestamptz,
           o.employee_id, o.employee_id,
           'Камера хранения № ' || (1 + x.n % 12)::text,
           x.admissibility, x.reason, x.expires_on,
           (p.reg_date + 4 + x.k + time '10:00')::timestamptz
      FROM pla_evidence x
      JOIN pla_case p ON p.n = x.n
      JOIN criminal_cases c ON c.case_number = p.case_number
      JOIN evidence_types et ON et.code = x.type_code
      JOIN employees o ON o.login = x.officer;

    -- Передача следователю — функцией этапа 2 от имени держателя
    FOR v_row IN
        SELECT e.employee_id, e.login
          FROM employees e
         WHERE e.login ~ '^ev-[0-9]{2}$'
         ORDER BY e.login
    LOOP
        PERFORM set_config('app.employee_id', v_row.employee_id::text, true);
        PERFORM fn_transfer_evidence(ev.evidence_id, c.investigator_id,
                                      'Кабинет следователя № ' || (1 + x.n % 20)::text,
                                      'Передача для проведения следственных действий')
          FROM pla_evidence x
          JOIN pla_case p ON p.n = x.n
          JOIN criminal_cases c ON c.case_number = p.case_number
          JOIN evidences ev ON ev.case_id = c.case_id AND ev.description = x.description
          JOIN employees inv ON inv.employee_id = c.investigator_id AND inv.is_active
         WHERE x.officer = v_row.login
           AND (x.n * 3 + x.k) % 5 IN (1, 2);
    END LOOP;

    -- Утеря (у не переданных доказательств): регистрирует следователь, держателю — напоминание
    CREATE TEMP TABLE pla_lost ON COMMIT DROP AS
    SELECT ev.evidence_id, ev.current_custodian_id AS custodian_id, ev.description, ev.received_at, c.investigator_id
      FROM pla_evidence x
      JOIN pla_case p ON p.n = x.n
      JOIN criminal_cases c ON c.case_number = p.case_number
      JOIN evidences ev ON ev.case_id = c.case_id AND ev.description = x.description
     WHERE (x.n * 3 + x.k) % 40 = 5;

    FOR v_row IN
        SELECT l.investigator_id
          FROM pla_lost l
         GROUP BY l.investigator_id
         ORDER BY l.investigator_id
    LOOP
        PERFORM set_config('app.employee_id', v_row.investigator_id::text, true);
        UPDATE evidences ev
           SET lost_at = l.received_at + interval '20 days',
               loss_note = 'Утеряно при перевозке',
               loss_registered_by = l.investigator_id
          FROM pla_lost l
         WHERE l.evidence_id = ev.evidence_id
           AND l.investigator_id = v_row.investigator_id;
    END LOOP;

    INSERT INTO notifications (evidence_id, recipient_employee_id, subject, body, channel,
                               delivery_status, created_at, sent_at, read_at)
    SELECT l.evidence_id, l.custodian_id, 'Зарегистрирована утеря доказательства',
           'Зарегистрирована утеря доказательства: ' || rtrim(l.description, '.') || '. Утеряно при перевозке',
           'in_app', 'read',
           l.received_at + interval '20 days', l.received_at + interval '20 days',
           l.received_at + interval '20 days 1 hour'
      FROM pla_lost l;

    -- ------------------------------------------------------------------------
    -- 7. Контрольные сроки: часть просрочена, часть наступает в ближайшие три дня,
    --    остальные впереди; у архивных дел большинство исполнено.
    -- ------------------------------------------------------------------------
    INSERT INTO case_deadlines (case_id, deadline_type, due_at, description, status, created_by)
    SELECT c.case_id, t.dtype, t.due_at, t.description, t.dstatus, c.investigator_id
      FROM pla_case p
      JOIN criminal_cases c ON c.case_number = p.case_number
      CROSS JOIN LATERAL (
            SELECT (ARRAY['investigation', 'expertise', 'hearing_preparation', 'court', 'appeal'])
                       [1 + (p.n + g) % CASE WHEN p.stage >= 3 THEN 5 ELSE 2 END] AS dtype,
                   CASE WHEN (p.n * 7 + g) % 10 < 2
                             THEN v_now - make_interval(hours => 5 + (p.n * 13 + g) % 1400)
                        WHEN (p.n * 7 + g) % 10 < 4
                             THEN v_now + make_interval(hours => 3 + (p.n * 3 + g) % 60)
                        ELSE v_now + make_interval(days => 12 + (p.n * 3 + g) % 180) END AS due_at,
                   CASE WHEN p.stage = 5
                             THEN (ARRAY['completed', 'completed', 'completed', 'cancelled', 'open'])[1 + (p.n + g) % 5]
                        WHEN (p.n + g) % 8 = 0 THEN 'completed'
                        ELSE 'open' END::varchar(20) AS dstatus,
                   CASE (ARRAY['investigation', 'expertise', 'hearing_preparation', 'court', 'appeal'])
                             [1 + (p.n + g) % CASE WHEN p.stage >= 3 THEN 5 ELSE 2 END]
                        WHEN 'investigation' THEN 'Представить материалы дела для продления срока расследования'
                        WHEN 'expertise' THEN 'Получить заключение экспертизы по делу'
                        WHEN 'hearing_preparation' THEN 'Подготовить материалы к судебному заседанию'
                        WHEN 'court' THEN 'Направить дело в суд для рассмотрения по существу'
                        ELSE 'Оценить основания для апелляционного представления' END AS description
              FROM generate_series(1, CASE WHEN p.big THEN 24 WHEN p.stage >= 2 THEN 1 + p.n % 3 ELSE 0 END) g
      ) t
     WHERE p.stage >= 2;

    -- ------------------------------------------------------------------------
    -- 8. Назначения прокуроров — функцией этапа 2 от имени руководителя прокуратуры.
    --    Прокурор подбирается по основной специализации и чередуется внутри неё,
    --    чтобы нагрузка была ровной; у каждого десятого дела прокурор позже сменён —
    --    в истории два назначения.
    -- ------------------------------------------------------------------------
    CREATE TEMP TABLE pla_prosecutor ON COMMIT DROP AS
    SELECT c.category_id, pp.employee_id,
           row_number() OVER (PARTITION BY c.category_id ORDER BY pp.employee_id) - 1 AS idx,
           count(*) OVER (PARTITION BY c.category_id) AS cnt
      FROM prosecutor_profiles pp
      JOIN employees e ON e.employee_id = pp.employee_id
      JOIN case_categories c
        ON c.code = v_categories[1 + (substring(e.login from '([0-9]+)$')::int - 1) % 3]
     WHERE e.login ~ '^pro-[0-9]{2}$' AND e.is_active AND pp.is_available;

    SELECT employee_id INTO v_head FROM employees WHERE login = 'head-01';
    PERFORM set_config('app.employee_id', v_head::text, true);

    -- Дела каждой категории по порядку номеров: номер по порядку, взятый по модулю
    -- числа прокуроров категории, раздаёт дела между ними поровну
    CREATE TEMP TABLE pla_assign ON COMMIT DROP AS
    SELECT c.case_id, c.category_id, p.n,
           row_number() OVER (PARTITION BY c.category_id ORDER BY p.n) - 1 AS turn
      FROM pla_case p
      JOIN criminal_cases c ON c.case_number = p.case_number
     WHERE p.stage >= 2 AND p.n % 20 <> 0;

    -- Первое назначение
    PERFORM fn_assign_prosecutor(a.case_id, first.employee_id, v_head, NULL)
      FROM pla_assign a
      JOIN LATERAL (
            SELECT x.employee_id
              FROM pla_prosecutor x
             WHERE x.category_id = a.category_id AND x.idx = a.turn % x.cnt
      ) first ON true;

    -- Время назначения отодвигается от текущего: смена закрывает прежнее назначение
    -- временем now(), а в одной транзакции оно то же, что у только что созданной записи
    UPDATE prosecutor_assignments pa
       SET assigned_at = least(c.registration_date + interval '35 days', now() - interval '1 minute')
      FROM pla_assign a
      JOIN criminal_cases c ON c.case_id = a.case_id
     WHERE pa.case_id = a.case_id AND pa.ended_at IS NULL AND a.n % 10 = 3;

    -- Смена прокурора у каждого десятого дела — следующим по очереди
    PERFORM fn_assign_prosecutor(a.case_id, second.employee_id, v_head, 'Смена прокурора: убытие в отпуск')
      FROM pla_assign a
      JOIN LATERAL (
            SELECT x.employee_id
              FROM pla_prosecutor x
             WHERE x.category_id = a.category_id AND x.idx = (a.turn + 1) % x.cnt
      ) second ON true
     WHERE a.n % 10 = 3;

    -- ------------------------------------------------------------------------
    -- 9. Заседания. Слоты расписания (будни 9:00–18:00, залы этого наполнения)
    --    пронумерованы заранее: прошедшие — от вчерашнего дня назад, будущие —
    --    от завтрашнего вперёд. Первое заседание дела занимает каждый четвёртый слот,
    --    остальные — второй, десятый, восемнадцатый и так далее. Классы слотов
    --    не пересекаются, поэтому в одном слоте одно заседание: зал и судья свободны.
    --    Прошедшие заседания записаны напрямую, будущие планирует функция этапа 2.
    -- ------------------------------------------------------------------------
    CREATE TEMP TABLE pla_hearing ON COMMIT DROP AS
    SELECT p.n, c.case_id, p.big, h.s, h.period, h.status,
           'clerk-' || lpad((1 + p.n % v_clerks)::text, 2, '0') AS clerk
      FROM pla_case p
      JOIN criminal_cases c ON c.case_number = p.case_number
      CROSS JOIN LATERAL (
            SELECT 1 AS s, 'past'::text AS period, 'completed'::varchar(20) AS status
            UNION ALL
            SELECT g, 'past', CASE WHEN g % 3 = 0 THEN 'postponed' ELSE 'completed' END
              FROM generate_series(2, 12) g WHERE p.big
            UNION ALL
            SELECT g, 'future', 'scheduled' FROM generate_series(1, 12) g WHERE p.big
            UNION ALL
            SELECT 2, 'past', CASE WHEN p.n % 2 = 0 THEN 'cancelled' ELSE 'postponed' END
             WHERE p.stage = 5 AND p.n % 4 = 0
            UNION ALL
            SELECT 2, 'past', 'postponed' WHERE p.stage = 4 AND NOT p.big AND p.n % 3 = 0
            UNION ALL
            SELECT 1, 'future', CASE WHEN p.n % 10 = 7 THEN 'confirmed' ELSE 'scheduled' END
             WHERE p.stage = 4 AND NOT p.big AND p.n % 5 <> 0
      ) h
     WHERE p.stage IN (4, 5);

    CREATE TEMP TABLE pla_slot ON COMMIT DROP AS
    SELECT row_number() OVER (ORDER BY is_past DESC, ord, room_no) - 1 AS slot_no,
           starts_at, ends_at, courtroom_id, room_no
      FROM (
            SELECT s.starts_at, s.ends_at, r.courtroom_id, r.room_no,
                   s.starts_at < date_trunc('day', v_now) AS is_past,
                   CASE WHEN s.starts_at < date_trunc('day', v_now) THEN -s.epoch ELSE s.epoch END AS ord
              FROM generate_series(v_today - 60, v_today + 45, interval '1 day') d
              CROSS JOIN generate_series(9, 17) h
              CROSS JOIN LATERAL (
                    SELECT (d + make_time(h, 0, 0))::timestamptz AS starts_at,
                           (d + make_time(h + 1, 0, 0))::timestamptz AS ends_at,
                           extract(epoch FROM (d + make_time(h, 0, 0))::timestamptz) AS epoch
              ) s
              CROSS JOIN (SELECT courtroom_id, room_no FROM pla_room WHERE is_active) r
             WHERE extract(isodow FROM d) <= 5
      ) q;

    -- Будущие слоты начинаются не раньше чем через час: заседание успевает начаться после наката
    SELECT min(slot_no) INTO v_future_base FROM pla_slot WHERE starts_at > v_now + interval '1 hour';

    -- Шаг слота: первый заседания дел идут через шаг, прочие — в два раза реже,
    -- с середины шага. Классы слотов не пересекаются: шаг чётный.
    SELECT count(*) FILTER (WHERE starts_at < date_trunc('day', v_now)), count(*)
      INTO v_past_slots, v_all_slots
      FROM pla_slot;
    v_future_slots := v_all_slots - v_past_slots;
    SELECT count(*) FILTER (WHERE period = 'past' AND s = 1),
           count(*) FILTER (WHERE period = 'future' AND s = 1),
           count(*) FILTER (WHERE period = 'past' AND s > 1),
           count(*) FILTER (WHERE period = 'future' AND s > 1)
      INTO v_first_past, v_first_future, v_other_past, v_other_future
      FROM pla_hearing;
    v_step_past := greatest(2, 2 * (3 * v_past_slots / 4 / greatest(v_first_past, 1)) / 2);
    v_step_future := greatest(2, 2 * (19 * v_future_slots / 20 / greatest(v_first_future, 1)) / 2);

    CREATE TEMP TABLE pla_hearing_slot ON COMMIT DROP AS
    SELECT r.n, r.case_id, r.big, r.s, r.period, r.status, r.clerk, s.slot_no, s.starts_at, s.ends_at, s.courtroom_id
      FROM (
            SELECT h.*, a.step * (CASE WHEN h.s = 1 THEN 0 ELSE 1 END) / 2
                        + a.step * (CASE WHEN h.s = 1 THEN 1 ELSE 2 END)
                          * (row_number() OVER (PARTITION BY h.period, h.s = 1 ORDER BY h.s, h.case_id) - 1) AS off
              FROM pla_hearing h
              JOIN (VALUES ('past', v_step_past), ('future', v_step_future)) a(period, step)
                ON a.period = h.period
      ) r
      JOIN pla_slot s
        ON s.slot_no = CASE WHEN r.period = 'future' THEN v_future_base + r.off ELSE r.off END;

    SELECT count(*) INTO v_planned FROM pla_hearing;
    IF (SELECT count(*) FROM pla_hearing_slot) <> v_planned THEN
        RAISE EXCEPTION 'Наполнение playground: слотов расписания хватило только на % заседаний из %. Уменьшите объёмы в начале блока или расширьте окно слотов',
            (SELECT count(*) FROM pla_hearing_slot), v_planned;
    END IF;

    CREATE TEMP TABLE pla_judge ON COMMIT DROP AS
    SELECT e.employee_id AS judge_id, row_number() OVER (ORDER BY e.employee_id) - 1 AS idx,
           count(*) OVER () AS cnt
      FROM employees e
      JOIN employee_roles er ON er.employee_id = e.employee_id
      JOIN roles r ON r.role_id = er.role_id AND r.code = 'JUDGE'
     WHERE e.login ~ '^judge-[0-9]{2}$' AND e.is_active;

    -- Прошедшие заседания: записывает секретарь суда
    FOR v_row IN
        SELECT e.employee_id, e.login
          FROM employees e
         WHERE e.login ~ '^clerk-[0-9]{2}$'
         ORDER BY e.login
    LOOP
        PERFORM set_config('app.employee_id', v_row.employee_id::text, true);
        INSERT INTO hearings (case_id, judge_id, courtroom_id, starts_at, ends_at, status,
                              result_summary, created_by, created_at)
        SELECT x.case_id, j.judge_id, x.courtroom_id, x.starts_at, x.ends_at, x.status,
               CASE WHEN x.status = 'completed'
                    THEN 'Судебное заседание проведено, исследованы доказательства по делу.' END,
               v_row.employee_id, x.starts_at - interval '5 days'
          FROM pla_hearing_slot x
          JOIN pla_judge j ON j.idx = x.slot_no % j.cnt
         WHERE x.period = 'past' AND x.clerk = v_row.login;
    END LOOP;

    -- Участники прошедших заседаний и их уведомления
    INSERT INTO hearing_participants (hearing_id, person_id, attendance_status, notification_required,
                                      notified_at, response_at, updated_by)
    SELECT DISTINCT ON (h.hearing_id, cp.person_id)
           h.hearing_id, cp.person_id,
           CASE WHEN h.status = 'completed'
                THEN (ARRAY['present', 'present', 'present', 'absent', 'confirmed'])[1 + (h.hearing_id + cp.person_id) % 5]
                ELSE (ARRAY['confirmed', 'declined', 'pending'])[1 + (h.hearing_id + cp.person_id) % 3] END::varchar(20),
           true, h.starts_at - interval '3 days', h.starts_at - interval '1 day', h.created_by
      FROM hearings h
      JOIN pla_hearing_slot x ON x.case_id = h.case_id AND x.starts_at = h.starts_at AND x.period = 'past'
      JOIN case_persons cp ON cp.case_id = h.case_id
                           AND cp.valid_from <= h.starts_at::date
                           AND (cp.valid_to IS NULL OR cp.valid_to >= h.starts_at::date)
     WHERE h.status <> 'cancelled';

    INSERT INTO notifications (hearing_id, recipient_person_id, subject, body, channel,
                               delivery_status, created_at, sent_at, read_at)
    SELECT h.hearing_id, hp.person_id, 'Назначено судебное заседание',
           'Заседание назначено на ' || to_char(h.starts_at, 'YYYY-MM-DD HH24:MI TZH:TZM'),
           'in_app', 'read',
           h.starts_at - interval '3 days', h.starts_at - interval '3 days', h.starts_at - interval '2 days'
      FROM hearings h
      JOIN pla_hearing_slot x ON x.case_id = h.case_id AND x.starts_at = h.starts_at AND x.period = 'past'
      JOIN hearing_participants hp ON hp.hearing_id = h.hearing_id;

    -- Будущие заседания: функцией этапа 2 — она же копирует участников и уведомляет лиц
    FOR v_row IN
        SELECT e.employee_id, e.login
          FROM employees e
         WHERE e.login ~ '^clerk-[0-9]{2}$'
         ORDER BY e.login
    LOOP
        PERFORM set_config('app.employee_id', v_row.employee_id::text, true);
        PERFORM fn_plan_hearing(x.case_id, j.judge_id, x.courtroom_id, x.starts_at, x.ends_at, v_row.employee_id)
          FROM pla_hearing_slot x
          JOIN pla_judge j ON j.idx = x.slot_no % j.cnt
         WHERE x.period = 'future' AND x.clerk = v_row.login;
    END LOOP;

    -- Функция этапа 2 создаёт заседание запланированным; часть секретарь подтвердил
    PERFORM set_config('app.employee_id', (SELECT employee_id::text FROM employees WHERE login = 'clerk-01'), true);
    UPDATE hearings h
       SET status = 'confirmed'
      FROM pla_hearing_slot x
     WHERE x.case_id = h.case_id AND x.starts_at = h.starts_at
       AND x.period = 'future' AND x.status = 'confirmed';

    -- История заседаний и уведомления сотрудникам (судья, секретарь, следователь,
    -- действующий прокурор) — по одной записи на событие, как это делает приложение.
    -- Старые уведомления прочитаны, свежие и о будущих заседаниях — нет.
    CREATE TEMP TABLE pla_event ON COMMIT DROP AS
    SELECT h.hearing_id, h.created_by, h.created_at AS at, 'HEARING_CREATED'::varchar(32) AS event_type
      FROM hearings h
      JOIN pla_hearing_slot x ON x.case_id = h.case_id AND x.starts_at = h.starts_at
    UNION ALL
    SELECT h.hearing_id, h.created_by, h.starts_at - interval '1 day', 'HEARING_RESCHEDULED'
      FROM hearings h
      JOIN pla_hearing_slot x ON x.case_id = h.case_id AND x.starts_at = h.starts_at AND x.period = 'past'
     WHERE h.status = 'postponed'
    UNION ALL
    SELECT h.hearing_id, h.created_by, h.starts_at - interval '2 days', 'HEARING_CANCELLED'
      FROM hearings h
      JOIN pla_hearing_slot x ON x.case_id = h.case_id AND x.starts_at = h.starts_at AND x.period = 'past'
     WHERE h.status = 'cancelled';

    INSERT INTO hearing_history (hearing_id, event_type, changed_by, changed_at)
    SELECT e.hearing_id, e.event_type, e.created_by, e.at FROM pla_event e;

    INSERT INTO user_notification (recipient_employee_id, hearing_id, hearing_history_id, event_type,
                                   message, created_at, read_at)
    SELECT r.employee_id, hh.hearing_id, hh.hearing_history_id, hh.event_type,
           CASE hh.event_type
                WHEN 'HEARING_CREATED'
                     THEN 'Назначено судебное заседание по делу ' || c.case_number || ' на ' || stamp
                WHEN 'HEARING_RESCHEDULED'
                     THEN 'Заседание перенесено на ' || stamp || ': перенос по ходатайству стороны'
                ELSE 'Заседание на ' || stamp || ' отменено: отказ судьи от рассмотрения дела' END,
           hh.changed_at,
           CASE WHEN hh.changed_at < v_now - interval '1 day' THEN hh.changed_at + interval '2 hours' END
      FROM hearing_history hh
      JOIN hearings h ON h.hearing_id = hh.hearing_id
      JOIN criminal_cases c ON c.case_id = h.case_id AND c.case_number LIKE 'PL-%'
      CROSS JOIN LATERAL (
            SELECT to_char(h.starts_at AT TIME ZONE 'Europe/Moscow', 'DD.MM.YYYY HH24:MI') || ' (Europe/Moscow)' AS stamp
      ) f
      CROSS JOIN LATERAL (
            SELECT h.judge_id AS employee_id
            UNION SELECT h.created_by
            UNION SELECT c.investigator_id
            UNION
            SELECT pa.prosecutor_id
              FROM prosecutor_assignments pa
             WHERE pa.case_id = h.case_id AND pa.ended_at IS NULL
      ) r;

    -- ------------------------------------------------------------------------
    -- 10. Приговоры по архивным делам — функцией этапа 2: она сохраняет приговор,
    --     завершает дело, создаёт архивную запись и переводит дело в архив.
    -- ------------------------------------------------------------------------
    CREATE TEMP TABLE pla_verdict ON COMMIT DROP AS
    SELECT case_id, judge_id, verdict_date, outcome, months,
           CASE WHEN outcome <> 'conviction' THEN NULL
                WHEN months IS NOT NULL
                     THEN 'Лишение свободы сроком ' || (months / 12) || ' лет ' || (months % 12) || ' месяцев'
                ELSE 'Штраф в размере ' || (10000 + n * 1000)::text || ' рублей' END AS penalty,
           CASE outcome WHEN 'conviction'
                             THEN 'Обвинительный приговор: вина подсудимого установлена исследованными в суде доказательствами.'
                        WHEN 'acquittal'
                             THEN 'Оправдательный приговор: представленных материалов недостаточно для вывода о виновности.'
                        ELSE 'Уголовное дело прекращено по нереабилитирующему основанию.' END AS summary,
           CASE WHEN verdict_date + 10 <= v_today THEN verdict_date + 10 END AS effective_date
      FROM (
            SELECT h.case_id, h.judge_id, p.n,
                   least((h.starts_at + interval '1 day')::date + p.n % 7, v_today - 1) AS verdict_date,
                   CASE WHEN p.n % 25 < 15 THEN 'conviction'
                        WHEN p.n % 25 < 18 THEN 'acquittal'
                        ELSE 'dismissal' END::varchar(20) AS outcome,
                   CASE WHEN p.n % 25 < 15 AND p.n % 10 < 7 THEN 6 + (p.n * 3) % 150 END AS months
              FROM pla_hearing_slot x
              JOIN pla_case p ON p.n = x.n AND p.stage = 5 AND x.s = 1
              JOIN hearings h ON h.case_id = x.case_id AND h.starts_at = x.starts_at
      ) v;

    FOR v_row IN
        SELECT j.judge_id FROM pla_judge j ORDER BY j.idx
    LOOP
        PERFORM set_config('app.employee_id', v_row.judge_id::text, true);
        PERFORM fn_record_verdict(v.case_id, v.judge_id, v.verdict_date, v.outcome, v.summary,
                                  v.penalty, v.months, v.effective_date)
          FROM pla_verdict v
         WHERE v.judge_id = v_row.judge_id;
    END LOOP;

    -- ------------------------------------------------------------------------
    -- 11. Напоминания по срокам — процедурой этапа 2; затем времена записей
    --     приводятся к срокам, чтобы старые напоминания были прочитанными.
    -- ------------------------------------------------------------------------
    CALL pr_generate_deadline_notifications();

    UPDATE notifications n
       SET created_at = least(d.due_at, v_now - interval '1 minute'),
           sent_at = least(d.due_at, v_now - interval '1 minute'),
           read_at = CASE WHEN d.due_at < v_now - interval '1 day' THEN d.due_at + interval '1 hour' END,
           delivery_status = CASE WHEN d.due_at < v_now - interval '1 day' THEN 'read' ELSE 'sent' END
      FROM case_deadlines d
     WHERE n.deadline_id = d.deadline_id
       AND n.recipient_employee_id IN (SELECT employee_id FROM employees WHERE login ~ '^inv-[0-9]{2}$');

    -- История статусов датирована днями после регистрации и датой приговора,
    -- а не моментом наката
    UPDATE case_status_history h
       SET changed_at = CASE ns.code
                WHEN 'investigation' THEN (c.registration_date + 3 + time '10:00')::timestamptz
                WHEN 'transferred_to_court' THEN (c.registration_date + 40 + time '10:00')::timestamptz
                WHEN 'hearing' THEN (c.registration_date + 70 + time '10:00')::timestamptz
                ELSE (v.verdict_date + time '10:00'
                      + CASE WHEN ns.code = 'archived' THEN interval '1 hour' ELSE interval '0' END)::timestamptz
           END
      FROM criminal_cases c
      JOIN case_statuses ns
        ON ns.code IN ('investigation', 'transferred_to_court', 'hearing', 'completed', 'archived')
      LEFT JOIN verdicts v ON v.case_id = c.case_id AND v.is_final
     WHERE h.case_id = c.case_id AND h.new_status_id = ns.status_id
       AND c.case_number LIKE 'PL-%';

    RAISE NOTICE 'Наполнение playground: % сотрудников, % лиц, % дел, % заседаний — % мс',
        (SELECT count(*) FROM pla_staff), v_persons, v_cases, v_planned,
        round(extract(epoch FROM clock_timestamp() - v_started) * 1000);
END;
$pg$;
