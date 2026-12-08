-- Представление для отображения (отчёт этапа 2, раздел 4): процессуальный статус лица
-- и итог судебного рассмотрения показаны рядом, но раздельно. Отдельного поля
-- «виновен» нет — так обеспечивается презумпция невиновности (FR-23).
-- Код роли добавлен рядом с названием, чтобы интерфейс работал с кодами справочника.
CREATE OR REPLACE VIEW v_person_case_status AS
SELECT p.person_id,
       p.last_name,
       p.first_name,
       p.middle_name,
       c.case_id,
       c.case_number,
       pr.code AS procedural_role_code,
       pr.name AS procedural_role,
       v.outcome AS court_outcome,
       v.verdict_date
  FROM persons p
  JOIN case_persons cp ON cp.person_id = p.person_id
  JOIN criminal_cases c ON c.case_id = cp.case_id
  JOIN procedural_roles pr ON pr.procedural_role_id = cp.procedural_role_id
  LEFT JOIN verdicts v ON v.case_id = c.case_id AND v.is_final;
