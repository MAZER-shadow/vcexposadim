-- Справочники: нужны приложению всегда, поэтому отделены от демонстрационных данных.

INSERT INTO roles (code, name) VALUES
('INVESTIGATOR', 'Следователь'),
('PROSECUTOR', 'Прокурор'),
('PROSECUTOR_HEAD', 'Прокурорский руководитель'),
('JUDGE', 'Судья'),
('COURT_CLERK', 'Секретарь суда'),
('EVIDENCE_OFFICER', 'Сотрудник хранения доказательств'),
('ADMIN', 'Администратор');

INSERT INTO case_categories (code, name) VALUES
('THEFT', 'Хищение имущества'),
('FRAUD', 'Мошенничество'),
('VIOLENCE', 'Преступления против личности');

-- Стадии дела из отчёта этапа 1: регистрация, расследование, передача в суд,
-- рассмотрение, завершение, архивирование
INSERT INTO case_statuses (code, name, is_final) VALUES
('registered', 'Зарегистрировано', false),
('investigation', 'Расследование', false),
('transferred_to_court', 'Передано в суд', false),
('hearing', 'Судебное рассмотрение', false),
('completed', 'Завершено', true),
('archived', 'В архиве', true);

INSERT INTO procedural_roles (code, name) VALUES
('suspect', 'Подозреваемый'),
('accused', 'Обвиняемый'),
('victim', 'Потерпевший'),
('witness', 'Свидетель'),
('other', 'Иное лицо');

INSERT INTO evidence_types (code, name) VALUES
('document', 'Документ'),
('photo', 'Фотоматериал'),
('digital', 'Цифровой носитель'),
('physical', 'Вещественное доказательство'),
('biological', 'Биологический образец');

INSERT INTO departments (name, department_type) VALUES
('Следственное управление', 'investigation'),
('Прокуратура города', 'prosecution'),
('Судебный участок № 1', 'court'),
('Центр хранения доказательств', 'evidence'),
('Администрация системы', 'administration');

INSERT INTO courtrooms (name, location, capacity) VALUES
('Зал № 101', 'Главный корпус, 1 этаж', 40),
('Зал № 204', 'Главный корпус, 2 этаж', 25);
