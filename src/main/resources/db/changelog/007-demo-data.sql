-- Демонстрационные данные (контекст demo): та же сцена, что в 02_seed.sql этапа 2.
-- Два дела в работе, одно завершено и архивировано с оправдательным приговором.
-- Хеши паролей здесь — заглушки: настоящие BCrypt-хеши при старте проставляет DemoAccountInitializer.

-- Сотрудники: по одному на роль
INSERT INTO employees (login, password_hash, last_name, first_name, middle_name, email, department_id) VALUES
('ivanov',    '$2b$12$demo_hash_investigator', 'Иванов',        'Иван',     'Петрович',   'ivanov@example.test',    (SELECT department_id FROM departments WHERE department_type = 'investigation')),
('petrov',    '$2b$12$demo_hash_prosecutor1',  'Петров',        'Алексей',  'Сергеевич',  'petrov@example.test',    (SELECT department_id FROM departments WHERE department_type = 'prosecution')),
('sidorov',   '$2b$12$demo_hash_prosecutor2',  'Сидоров',       'Дмитрий',  'Олегович',   'sidorov@example.test',   (SELECT department_id FROM departments WHERE department_type = 'prosecution')),
('smirnova',  '$2b$12$demo_hash_head',         'Смирнова',      'Елена',    'Викторовна', 'smirnova@example.test',  (SELECT department_id FROM departments WHERE department_type = 'prosecution')),
('kuznetsov', '$2b$12$demo_hash_judge',        'Кузнецов',      'Павел',    'Игоревич',   'kuznetsov@example.test', (SELECT department_id FROM departments WHERE department_type = 'court')),
('orlova',    '$2b$12$demo_hash_clerk',        'Орлова',        'Мария',    'Андреевна',  'orlova@example.test',    (SELECT department_id FROM departments WHERE department_type = 'court')),
('volkov',    '$2b$12$demo_hash_evidence',     'Волков',        'Николай',  'Романович',  'volkov@example.test',    (SELECT department_id FROM departments WHERE department_type = 'evidence')),
('admin',     '$2b$12$demo_hash_admin',        'Администратор', 'Системы',  NULL,         'admin@example.test',     (SELECT department_id FROM departments WHERE department_type = 'administration'));

INSERT INTO employee_roles (employee_id, role_id)
SELECT e.employee_id, r.role_id
  FROM (VALUES
        ('ivanov', 'INVESTIGATOR'),
        ('petrov', 'PROSECUTOR'),
        ('sidorov', 'PROSECUTOR'),
        ('smirnova', 'PROSECUTOR_HEAD'),
        ('kuznetsov', 'JUDGE'),
        ('orlova', 'COURT_CLERK'),
        ('volkov', 'EVIDENCE_OFFICER'),
        ('admin', 'ADMIN')
       ) x(login, role_code)
  JOIN employees e ON e.login = x.login
  JOIN roles r ON r.code = x.role_code;

INSERT INTO prosecutor_profiles (employee_id, max_active_cases, is_available, specialization_note)
SELECT employee_id, 3, true, 'Специализация определяется справочником категорий'
  FROM employees
 WHERE login IN ('petrov', 'sidorov');

INSERT INTO prosecutor_categories (employee_id, category_id)
SELECT e.employee_id, c.category_id
  FROM (VALUES ('petrov', 'THEFT'), ('petrov', 'FRAUD'), ('sidorov', 'VIOLENCE'), ('sidorov', 'FRAUD')) x(login, category_code)
  JOIN employees e ON e.login = x.login
  JOIN case_categories c ON c.code = x.category_code;

INSERT INTO persons (last_name, first_name, middle_name, birth_date, email, phone) VALUES
('Козлов',   'Андрей', 'Ильич',        DATE '1994-03-12', 'kozlov@example.test',   '+7-900-000-00-01'),
('Морозова', 'Анна',   'Павловна',     DATE '1988-07-21', 'morozova@example.test', '+7-900-000-00-02'),
('Федоров',  'Михаил', 'Денисович',    DATE '1991-11-02', 'fedorov@example.test',  '+7-900-000-00-03'),
('Соколова', 'Ольга',  'Владимировна', DATE '1982-01-30', 'sokolova@example.test', '+7-900-000-00-04');

-- Дела регистрируются в статусе registered, затем проходят стадии по правилам триггера статусов
INSERT INTO criminal_cases (case_number, registration_date, article_code, category_id, status_id,
                            investigator_id, department_id, investigation_deadline, limitation_date, short_description)
SELECT x.case_number, x.registration_date, x.article_code, c.category_id, s.status_id,
       i.employee_id, d.department_id, x.investigation_deadline, x.limitation_date, x.description
  FROM (VALUES
        ('P-2026-001', DATE '2026-09-10', '158.1', 'THEFT',   DATE '2026-12-10', DATE '2031-09-10', 'Хищение имущества из складского помещения.'),
        ('P-2026-002', DATE '2026-09-20', '159.2', 'FRAUD',   DATE '2026-12-20', DATE '2031-09-20', 'Предполагаемое мошенничество при заключении договора.'),
        ('P-2026-003', DATE '2026-08-01', '111.1', 'VIOLENCE', DATE '2026-10-01', DATE '2031-08-01', 'Уголовное дело по факту причинения вреда здоровью.')
       ) x(case_number, registration_date, article_code, category_code, investigation_deadline, limitation_date, description)
  JOIN case_categories c ON c.code = x.category_code
  JOIN case_statuses s ON s.code = 'registered'
  JOIN employees i ON i.login = 'ivanov'
  JOIN departments d ON d.department_type = 'investigation';

SELECT set_config('app.employee_id', (SELECT employee_id::text FROM employees WHERE login = 'ivanov'), true);

UPDATE criminal_cases
   SET status_id = (SELECT status_id FROM case_statuses WHERE code = 'investigation')
 WHERE case_number IN ('P-2026-001', 'P-2026-002', 'P-2026-003');

UPDATE criminal_cases
   SET status_id = (SELECT status_id FROM case_statuses WHERE code = 'transferred_to_court')
 WHERE case_number = 'P-2026-003';

UPDATE criminal_cases
   SET status_id = (SELECT status_id FROM case_statuses WHERE code = 'hearing')
 WHERE case_number = 'P-2026-003';

INSERT INTO case_persons (case_id, person_id, procedural_role_id, note)
SELECT c.case_id, p.person_id, pr.procedural_role_id, x.note
  FROM (VALUES
        ('P-2026-001', 'Козлов',   'suspect', 'Процессуальный статус: подозреваемый.'),
        ('P-2026-001', 'Морозова', 'victim',  'Потерпевшая сторона.'),
        ('P-2026-002', 'Федоров',  'accused', 'Процессуальный статус: обвиняемый.'),
        ('P-2026-002', 'Соколова', 'witness', 'Свидетель по делу.'),
        ('P-2026-003', 'Козлов',   'accused', 'Процессуальный статус указан отдельно от результата суда.')
       ) x(case_number, last_name, role_code, note)
  JOIN criminal_cases c ON c.case_number = x.case_number
  JOIN persons p ON p.last_name = x.last_name
  JOIN procedural_roles pr ON pr.code = x.role_code;

-- Назначения выполняются функцией этапа 2 от имени прокурорского руководителя
SELECT set_config('app.employee_id', (SELECT employee_id::text FROM employees WHERE login = 'smirnova'), true);

SELECT fn_assign_prosecutor(
    (SELECT case_id FROM criminal_cases WHERE case_number = 'P-2026-001'),
    (SELECT employee_id FROM employees WHERE login = 'petrov'),
    (SELECT employee_id FROM employees WHERE login = 'smirnova'),
    NULL);

SELECT fn_assign_prosecutor(
    (SELECT case_id FROM criminal_cases WHERE case_number = 'P-2026-002'),
    (SELECT employee_id FROM employees WHERE login = 'sidorov'),
    (SELECT employee_id FROM employees WHERE login = 'smirnova'),
    NULL);

-- Доказательство регистрирует сотрудник хранения; передачу выполняет функция этапа 2
SELECT set_config('app.employee_id', (SELECT employee_id::text FROM employees WHERE login = 'volkov'), true);

INSERT INTO evidences (case_id, evidence_type_id, description, registered_by, current_custodian_id,
                       current_location, admissibility_status, storage_expires_at)
SELECT c.case_id, et.evidence_type_id, 'Мобильный телефон, изъятый при осмотре.', officer.employee_id,
       officer.employee_id, 'Камера хранения № 2', 'under_review', DATE '2027-09-01'
  FROM criminal_cases c
  JOIN evidence_types et ON et.code = 'digital'
  JOIN employees officer ON officer.login = 'volkov'
 WHERE c.case_number = 'P-2026-001';

SELECT fn_transfer_evidence(
    (SELECT evidence_id FROM evidences WHERE description LIKE 'Мобильный телефон%'),
    (SELECT employee_id FROM employees WHERE login = 'ivanov'),
    'Следственный кабинет № 3',
    'Передача для проведения следственного действия');

SELECT set_config('app.employee_id', (SELECT employee_id::text FROM employees WHERE login = 'ivanov'), true);

INSERT INTO case_deadlines (case_id, deadline_type, due_at, description, created_by)
SELECT c.case_id, 'hearing_preparation', now() + interval '3 days',
       'Подготовить материалы к назначенному судебному заседанию', e.employee_id
  FROM criminal_cases c
  JOIN employees e ON e.login = 'ivanov'
 WHERE c.case_number = 'P-2026-001';

-- Завершённое заседание в истории дела P-2026-003
SELECT set_config('app.employee_id', (SELECT employee_id::text FROM employees WHERE login = 'orlova'), true);

INSERT INTO hearings (case_id, judge_id, courtroom_id, starts_at, ends_at, status, result_summary, created_by)
SELECT c.case_id, j.employee_id, cr.courtroom_id,
       TIMESTAMPTZ '2026-10-20 10:00:00+03', TIMESTAMPTZ '2026-10-20 11:30:00+03',
       'completed', 'Судебное заседание завершено, принято итоговое решение.', clerk.employee_id
  FROM criminal_cases c
  JOIN employees j ON j.login = 'kuznetsov'
  JOIN courtrooms cr ON cr.name = 'Зал № 101'
  JOIN employees clerk ON clerk.login = 'orlova'
 WHERE c.case_number = 'P-2026-003';

INSERT INTO hearing_participants (hearing_id, person_id, attendance_status, notified_at)
SELECT h.hearing_id, p.person_id, 'present', now()
  FROM hearings h
  JOIN criminal_cases c ON c.case_id = h.case_id AND c.case_number = 'P-2026-003'
  JOIN case_persons cp ON cp.case_id = c.case_id
  JOIN persons p ON p.person_id = cp.person_id;

-- Итоговый приговор — функцией этапа 2: она сохраняет приговор, завершает дело,
-- создаёт архивную запись и переводит дело в архив
SELECT set_config('app.employee_id', (SELECT employee_id::text FROM employees WHERE login = 'kuznetsov'), true);

SELECT fn_record_verdict(
    (SELECT case_id FROM criminal_cases WHERE case_number = 'P-2026-003'),
    (SELECT employee_id FROM employees WHERE login = 'kuznetsov'),
    DATE '2026-10-20', 'acquittal',
    'Оправдательный приговор: представленных материалов недостаточно для вывода о виновности.');

-- Будущее заседание по делу P-2026-001, его участники и уведомления — функцией этапа 2
SELECT set_config('app.employee_id', (SELECT employee_id::text FROM employees WHERE login = 'orlova'), true);

SELECT fn_plan_hearing(
    (SELECT case_id FROM criminal_cases WHERE case_number = 'P-2026-001'),
    (SELECT employee_id FROM employees WHERE login = 'kuznetsov'),
    (SELECT courtroom_id FROM courtrooms WHERE name = 'Зал № 204'),
    now() + interval '23 days',
    now() + interval '23 days 1 hour',
    (SELECT employee_id FROM employees WHERE login = 'orlova'));

-- Напоминания по срокам — процедурой этапа 2
CALL pr_generate_deadline_notifications();
