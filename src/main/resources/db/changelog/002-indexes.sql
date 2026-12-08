-- Индексы под сценарии UC-2 … UC-7. Состав и имена — раздел 9 отчёта этапа 2.

-- UC-6, UC-7: дела по статусу и контрольной дате
CREATE INDEX idx_cases_status_deadline ON criminal_cases (status_id, investigation_deadline);

-- UC-2, UC-7: список дел конкретного следователя
CREATE INDEX idx_cases_investigator ON criminal_cases (investigator_id, registration_date);

-- UC-4: поиск дел по физическому лицу
CREATE INDEX idx_case_persons_person ON case_persons (person_id);

-- UC-4: подбор прокуроров по специализации
CREATE INDEX idx_prosecutor_categories_category ON prosecutor_categories (category_id);

-- UC-4: на одно дело — не более одного действующего прокурора
CREATE UNIQUE INDEX ux_one_active_assignment ON prosecutor_assignments (case_id) WHERE ended_at IS NULL;

-- UC-4: подсчёт текущей нагрузки прокурора
CREATE INDEX idx_assignments_prosecutor ON prosecutor_assignments (prosecutor_id) WHERE ended_at IS NULL;

-- UC-3: доказательства дела по дате получения
CREATE INDEX idx_evidences_case ON evidences (case_id, received_at);

-- UC-3: история передачи конкретного доказательства
CREATE INDEX idx_transfers_history ON evidence_transfers (evidence_id, transferred_at);

-- UC-5: заседания за период и по статусу
CREATE INDEX idx_hearings_calendar ON hearings (starts_at, status);

-- UC-5: поиск заседаний по участнику
CREATE INDEX idx_hearing_person ON hearing_participants (person_id);

-- UC-5, UC-7: уведомления конкретного сотрудника
CREATE INDEX idx_notifications_employee ON notifications (recipient_employee_id, created_at);

-- UC-6: не более одного итогового приговора на дело
CREATE UNIQUE INDEX ux_one_final_verdict ON verdicts (case_id) WHERE is_final;

-- UC-6: решения судьи за период
CREATE INDEX idx_verdicts_judge_date ON verdicts (judge_id, verdict_date);

-- UC-7: открытые и просроченные контрольные сроки
CREATE INDEX idx_deadlines_status_date ON case_deadlines (status, due_at);

-- UC-20: история действий по объекту
CREATE INDEX idx_audit_object ON audit_log (entity_name, entity_id, created_at);
