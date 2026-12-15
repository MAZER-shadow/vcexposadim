-- ============================================================================
-- Presumption: триггеры, функции и процедура уровня хранения этапа 2.
--
-- Файл выполняется целиком (splitStatements: false) и переигрывается при каждом
-- изменении, поэтому содержит только CREATE OR REPLACE и DROP ... IF EXISTS
-- и может выполняться повторно. Состав объектов — отчёт этапа 2, разделы 6 и 8.
-- ============================================================================

-- ----------------------------------------------------------------------------
-- Служебная функция: сотрудник, от имени которого идёт запись.
-- Приложение передаёт его идентификатор через настройку соединения app.employee_id.
-- Пусто, если операцию выполняет система или запись идёт напрямую через SQL.
-- ----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION fn_current_employee()
RETURNS bigint
LANGUAGE sql STABLE AS $$
    SELECT NULLIF(current_setting('app.employee_id', true), '')::bigint
$$;

-- ----------------------------------------------------------------------------
-- Статусы дела (отчёт этапа 2, раздел 6, «Триггер статусов дела»).
-- Проверяет допустимую последовательность переходов; требует итоговый приговор
-- перед завершением дела и запись архива перед архивированием.
-- ----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION fn_check_case_status()
RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    v_old_status varchar(30);
    v_new_status varchar(30);
BEGIN
    SELECT code INTO v_new_status FROM case_statuses WHERE status_id = NEW.status_id;

    IF TG_OP = 'INSERT' THEN
        IF v_new_status <> 'registered' THEN
            RAISE EXCEPTION 'Новое дело должно иметь статус registered';
        END IF;
        RETURN NEW;
    END IF;

    IF NEW.status_id IS NOT DISTINCT FROM OLD.status_id THEN
        RETURN NEW;
    END IF;

    SELECT code INTO v_old_status FROM case_statuses WHERE status_id = OLD.status_id;

    -- Стадии отчёта этапа 1: регистрация, расследование, передача в суд, рассмотрение,
    -- завершение, архивирование
    IF NOT (
        (v_old_status = 'registered' AND v_new_status = 'investigation') OR
        (v_old_status = 'investigation' AND v_new_status = 'transferred_to_court') OR
        (v_old_status = 'transferred_to_court' AND v_new_status = 'hearing') OR
        (v_old_status = 'hearing' AND v_new_status = 'completed') OR
        (v_old_status = 'completed' AND v_new_status = 'archived')
    ) THEN
        RAISE EXCEPTION 'Недопустимый переход статуса дела: % -> %', v_old_status, v_new_status;
    END IF;

    IF v_new_status IN ('completed', 'archived') AND NOT EXISTS
        (SELECT 1 FROM verdicts v WHERE v.case_id = NEW.case_id AND v.is_final) THEN
        RAISE EXCEPTION 'Завершить или архивировать дело можно только после регистрации итогового приговора';
    END IF;

    IF v_new_status = 'archived' AND NOT EXISTS
        (SELECT 1 FROM archive_records ar WHERE ar.case_id = NEW.case_id) THEN
        RAISE EXCEPTION 'Для архивирования необходимо создать запись архива';
    END IF;

    RETURN NEW;
END;
$$;

-- История статусов (отчёт этапа 2, раздел 6, «Триггер истории статусов»):
-- автоматически добавляет старый и новый статус в case_status_history
CREATE OR REPLACE FUNCTION fn_record_case_status()
RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.status_id IS DISTINCT FROM OLD.status_id THEN
        INSERT INTO case_status_history (case_id, old_status_id, new_status_id, changed_by, comment)
        VALUES (NEW.case_id, OLD.status_id, NEW.status_id, fn_current_employee(), 'Изменение статуса дела');
    END IF;
    RETURN NEW;
END;
$$;

CREATE OR REPLACE TRIGGER trg_case_status_check
BEFORE INSERT OR UPDATE OF status_id ON criminal_cases
FOR EACH ROW EXECUTE FUNCTION fn_check_case_status();

CREATE OR REPLACE TRIGGER trg_case_status_history
AFTER UPDATE OF status_id ON criminal_cases
FOR EACH ROW EXECUTE FUNCTION fn_record_case_status();

-- ----------------------------------------------------------------------------
-- Передача доказательства (отчёт этапа 2, раздел 6, «Триггеры передачи доказательства»).
-- Первый триггер проверяет текущего держателя, второй обновляет держателя и место хранения,
-- третий запрещает редактировать и удалять прежние записи передачи.
-- ----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION fn_check_evidence_transfer()
RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    v_holder bigint;
    v_location varchar(200);
    v_active boolean;
BEGIN
    SELECT current_custodian_id, current_location
      INTO v_holder, v_location
      FROM evidences
     WHERE evidence_id = NEW.evidence_id
       FOR UPDATE;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Доказательство % не найдено', NEW.evidence_id;
    END IF;
    IF NEW.from_employee_id <> v_holder THEN
        RAISE EXCEPTION 'Передать доказательство может только текущий ответственный сотрудник';
    END IF;
    IF NEW.to_employee_id = NEW.from_employee_id THEN
        RAISE EXCEPTION 'Отправитель и получатель должны различаться';
    END IF;
    SELECT is_active INTO v_active FROM employees WHERE employee_id = NEW.to_employee_id;
    IF NOT FOUND OR NOT v_active THEN
        RAISE EXCEPTION 'Получатель отсутствует или неактивен';
    END IF;
    NEW.from_location := v_location;
    RETURN NEW;
END;
$$;

CREATE OR REPLACE FUNCTION fn_apply_evidence_transfer()
RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    UPDATE evidences
       SET current_custodian_id = NEW.to_employee_id,
           current_location = NEW.to_location
     WHERE evidence_id = NEW.evidence_id;
    RETURN NEW;
END;
$$;

CREATE OR REPLACE TRIGGER trg_evidence_transfer_check
BEFORE INSERT ON evidence_transfers
FOR EACH ROW EXECUTE FUNCTION fn_check_evidence_transfer();

CREATE OR REPLACE TRIGGER trg_evidence_transfer_apply
AFTER INSERT ON evidence_transfers
FOR EACH ROW EXECUTE FUNCTION fn_apply_evidence_transfer();

CREATE OR REPLACE FUNCTION fn_protect_evidence_transfer_history()
RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'История передачи доказательств неизменяема: добавьте новую операцию вместо редактирования старой';
END;
$$;

CREATE OR REPLACE TRIGGER protect_transfer_history
BEFORE UPDATE OR DELETE ON evidence_transfers
FOR EACH ROW EXECUTE FUNCTION fn_protect_evidence_transfer_history();

-- ----------------------------------------------------------------------------
-- Судебное расписание защищают ограничения EXCLUDE ex_hearing_room_time и
-- ex_hearing_judge_time (отчёт этапа 2, раздел 6; файл 009-hearing-schedule).
-- Более ранний вариант проекта проверял расписание триггером. На базах, где он
-- остался, триггер и его функция удаляются: иначе одна проверка выполнялась бы дважды.
-- ----------------------------------------------------------------------------
DROP TRIGGER IF EXISTS trg_hearing_check ON hearings;
DROP FUNCTION IF EXISTS fn_check_hearing();

-- ----------------------------------------------------------------------------
-- Приговор и архив (отчёт этапа 2, раздел 6, «Триггеры приговора и архива»):
-- проверяют роль судьи, дату приговора и соответствие архивной записи делу.
-- ----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION fn_check_verdict()
RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.verdict_date > CURRENT_DATE THEN
        RAISE EXCEPTION 'Дата приговора не может быть в будущем';
    END IF;
    IF NOT EXISTS (
        SELECT 1
          FROM employees e
          JOIN employee_roles er ON er.employee_id = e.employee_id
          JOIN roles r ON r.role_id = er.role_id
         WHERE e.employee_id = NEW.judge_id
           AND e.is_active
           AND r.code = 'JUDGE'
    ) THEN
        RAISE EXCEPTION 'Приговор должен быть вынесен активным сотрудником с ролью JUDGE';
    END IF;
    RETURN NEW;
END;
$$;

CREATE OR REPLACE TRIGGER trg_verdict_check
BEFORE INSERT OR UPDATE ON verdicts
FOR EACH ROW EXECUTE FUNCTION fn_check_verdict();

CREATE OR REPLACE FUNCTION fn_check_archive_record()
RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    v_verdict_case_id bigint;
    v_is_final boolean;
BEGIN
    SELECT case_id, is_final
      INTO v_verdict_case_id, v_is_final
      FROM verdicts
     WHERE verdict_id = NEW.verdict_id;
    IF NOT FOUND OR v_verdict_case_id <> NEW.case_id OR NOT v_is_final THEN
        RAISE EXCEPTION 'Архивная запись должна ссылаться на итоговый приговор этого же уголовного дела';
    END IF;
    IF NOT EXISTS (
        SELECT 1
          FROM criminal_cases c
          JOIN case_statuses s ON s.status_id = c.status_id
         WHERE c.case_id = NEW.case_id
           AND s.code IN ('completed', 'archived')
    ) THEN
        RAISE EXCEPTION 'В архив можно поместить только завершенное уголовное дело';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM employees WHERE employee_id = NEW.archived_by AND is_active) THEN
        RAISE EXCEPTION 'Архивировать дело может только активный сотрудник';
    END IF;
    RETURN NEW;
END;
$$;

CREATE OR REPLACE TRIGGER trg_archive_record_check
BEFORE INSERT OR UPDATE ON archive_records
FOR EACH ROW EXECUTE FUNCTION fn_check_archive_record();

-- ----------------------------------------------------------------------------
-- Аудит (отчёт этапа 2, раздел 6, «Триггеры аудита»): сохраняет операции INSERT,
-- UPDATE и DELETE для основных объектов в audit_log. В TG_ARGV[0] передаётся имя
-- колонки первичного ключа таблицы.
-- ----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION fn_audit_row()
RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    v_old jsonb;
    v_new jsonb;
    v_payload jsonb;
BEGIN
    IF TG_OP = 'INSERT' THEN
        v_new := to_jsonb(NEW);
        v_payload := v_new;
    ELSIF TG_OP = 'UPDATE' THEN
        v_old := to_jsonb(OLD);
        v_new := to_jsonb(NEW);
        v_payload := v_new;
    ELSE
        v_old := to_jsonb(OLD);
        v_payload := v_old;
    END IF;

    INSERT INTO audit_log (employee_id, entity_name, entity_id, action_code, old_data, new_data)
    VALUES (fn_current_employee(), TG_TABLE_NAME, (v_payload ->> TG_ARGV[0])::bigint, TG_OP, v_old, v_new);
    RETURN NULL;
END;
$$;

CREATE OR REPLACE TRIGGER trg_audit_cases
AFTER INSERT OR UPDATE OR DELETE ON criminal_cases
FOR EACH ROW EXECUTE FUNCTION fn_audit_row('case_id');

CREATE OR REPLACE TRIGGER trg_audit_evidences
AFTER INSERT OR UPDATE OR DELETE ON evidences
FOR EACH ROW EXECUTE FUNCTION fn_audit_row('evidence_id');

CREATE OR REPLACE TRIGGER trg_audit_assignments
AFTER INSERT OR UPDATE OR DELETE ON prosecutor_assignments
FOR EACH ROW EXECUTE FUNCTION fn_audit_row('assignment_id');

CREATE OR REPLACE TRIGGER trg_audit_hearings
AFTER INSERT OR UPDATE OR DELETE ON hearings
FOR EACH ROW EXECUTE FUNCTION fn_audit_row('hearing_id');

CREATE OR REPLACE TRIGGER trg_audit_verdicts
AFTER INSERT OR UPDATE OR DELETE ON verdicts
FOR EACH ROW EXECUTE FUNCTION fn_audit_row('verdict_id');

CREATE OR REPLACE TRIGGER trg_audit_archive
AFTER INSERT OR UPDATE OR DELETE ON archive_records
FOR EACH ROW EXECUTE FUNCTION fn_audit_row('archive_id');

-- Целостность аудита (NFR-12): журнал только дополняется
CREATE OR REPLACE FUNCTION fn_protect_audit_log()
RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'Журнал аудита предназначен только для добавления записей';
END;
$$;

CREATE OR REPLACE TRIGGER trg_audit_protect
BEFORE UPDATE OR DELETE ON audit_log
FOR EACH ROW EXECUTE FUNCTION fn_protect_audit_log();

-- ============================================================================
-- Прикладные функции и процедура (отчёт этапа 2, раздел 8): шесть функций
-- и одна процедура. Кандидаты, назначение, заседание, приговор и поиск
-- выполняются на стороне СУБД, чтобы правила применялись одинаково из любого клиента.
-- ============================================================================

-- Возвращает доступных прокуроров, их текущую нагрузку и совпадение специализации
-- с категорией дела. Первыми идут специализация и наименьшая нагрузка.
CREATE OR REPLACE FUNCTION fn_recommend_prosecutor(p_case_id bigint)
RETURNS TABLE (
    prosecutor_id bigint,
    full_name text,
    active_cases bigint,
    max_active_cases integer,
    specialization_match boolean
)
LANGUAGE plpgsql STABLE AS $$
DECLARE
    v_category_id bigint;
BEGIN
    SELECT category_id INTO v_category_id
      FROM criminal_cases
     WHERE case_id = p_case_id;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Уголовное дело % не найдено', p_case_id;
    END IF;

    RETURN QUERY
    SELECT pp.employee_id,
           concat_ws(' ', e.last_name, e.first_name, e.middle_name)::text,
           count(pa.assignment_id),
           pp.max_active_cases,
           EXISTS (SELECT 1 FROM prosecutor_categories pc
                    WHERE pc.employee_id = pp.employee_id
                      AND pc.category_id = v_category_id)
      FROM prosecutor_profiles pp
      JOIN employees e ON e.employee_id = pp.employee_id
      JOIN employee_roles er ON er.employee_id = e.employee_id
      JOIN roles r ON r.role_id = er.role_id AND r.code = 'PROSECUTOR'
      LEFT JOIN prosecutor_assignments pa
        ON pa.prosecutor_id = pp.employee_id
       AND pa.ended_at IS NULL
       AND pa.case_id <> p_case_id
     WHERE e.is_active
       AND pp.is_available
     GROUP BY pp.employee_id, e.last_name, e.first_name, e.middle_name, pp.max_active_cases
    HAVING count(pa.assignment_id) < pp.max_active_cases
     ORDER BY EXISTS (SELECT 1 FROM prosecutor_categories pc
                       WHERE pc.employee_id = pp.employee_id
                         AND pc.category_id = v_category_id) DESC,
              count(pa.assignment_id),
              e.last_name, e.first_name;
END;
$$;

-- Назначает прокурора на дело. Проверяет роль руководителя или администратора,
-- доступность прокурора, лимит нагрузки и причину при несовпадении специализации.
-- Предыдущее действующее назначение закрывается.
CREATE OR REPLACE FUNCTION fn_assign_prosecutor(
    p_case_id bigint,
    p_prosecutor_id bigint,
    p_assigned_by bigint,
    p_reason text DEFAULT NULL
)
RETURNS bigint
LANGUAGE plpgsql AS $$
DECLARE
    v_category_id bigint;
    v_max integer;
    v_active_count integer;
    v_match boolean;
    v_assignment_id bigint;
BEGIN
    SELECT category_id INTO v_category_id
      FROM criminal_cases
     WHERE case_id = p_case_id
       FOR UPDATE;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Уголовное дело % не найдено', p_case_id;
    END IF;

    IF NOT EXISTS (
        SELECT 1
          FROM employees e
          JOIN employee_roles er ON er.employee_id = e.employee_id
          JOIN roles r ON r.role_id = er.role_id
         WHERE e.employee_id = p_assigned_by
           AND e.is_active
           AND r.code IN ('PROSECUTOR_HEAD', 'ADMIN')
    ) THEN
        RAISE EXCEPTION 'Назначение доступно прокурорскому руководителю или администратору';
    END IF;

    SELECT pp.max_active_cases INTO v_max
      FROM prosecutor_profiles pp
      JOIN employees e ON e.employee_id = pp.employee_id
     WHERE pp.employee_id = p_prosecutor_id
       AND pp.is_available
       AND e.is_active
       FOR UPDATE OF pp;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Прокурор отсутствует, неактивен или недоступен';
    END IF;
    IF NOT EXISTS (
        SELECT 1
          FROM employee_roles er
          JOIN roles r ON r.role_id = er.role_id
         WHERE er.employee_id = p_prosecutor_id
           AND r.code = 'PROSECUTOR'
    ) THEN
        RAISE EXCEPTION 'У сотрудника отсутствует роль PROSECUTOR';
    END IF;

    SELECT count(*) INTO v_active_count
      FROM prosecutor_assignments
     WHERE prosecutor_id = p_prosecutor_id
       AND ended_at IS NULL
       AND case_id <> p_case_id;
    IF v_active_count >= v_max THEN
        RAISE EXCEPTION 'Превышен лимит активных дел прокурора (% из %)', v_active_count, v_max;
    END IF;

    SELECT EXISTS (
        SELECT 1
          FROM prosecutor_categories
         WHERE employee_id = p_prosecutor_id
           AND category_id = v_category_id
    ) INTO v_match;
    IF NOT v_match AND NULLIF(trim(p_reason), '') IS NULL THEN
        RAISE EXCEPTION 'При назначении прокурора без подходящей специализации укажите причину';
    END IF;

    UPDATE prosecutor_assignments
       SET ended_at = now()
     WHERE case_id = p_case_id
       AND ended_at IS NULL;

    INSERT INTO prosecutor_assignments (case_id, prosecutor_id, assigned_by, reason)
    VALUES (p_case_id, p_prosecutor_id, p_assigned_by, p_reason)
    RETURNING assignment_id INTO v_assignment_id;

    RETURN v_assignment_id;
END;
$$;

-- Создаёт запись о передаче доказательства. Отправителя берёт из текущего держателя;
-- триггеры проверяют его и обновляют место хранения.
CREATE OR REPLACE FUNCTION fn_transfer_evidence(
    p_evidence_id bigint,
    p_to_employee_id bigint,
    p_to_location varchar,
    p_note text DEFAULT NULL
)
RETURNS bigint
LANGUAGE plpgsql AS $$
DECLARE
    v_from_employee_id bigint;
    v_transfer_id bigint;
BEGIN
    SELECT current_custodian_id INTO v_from_employee_id
      FROM evidences
     WHERE evidence_id = p_evidence_id
       FOR UPDATE;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Доказательство % не найдено', p_evidence_id;
    END IF;

    INSERT INTO evidence_transfers (evidence_id, from_employee_id, to_employee_id,
                                    from_location, to_location, note)
    VALUES (p_evidence_id, v_from_employee_id, p_to_employee_id,
            'определяется триггером', p_to_location, p_note)
    RETURNING transfer_id INTO v_transfer_id;

    RETURN v_transfer_id;
END;
$$;

-- Планирует заседание (FR-16, FR-17). Проверяет, что время будущее и что план составляет
-- секретарь суда или администратор. Конфликт судьи или зала отклоняют ограничения
-- расписания ex_hearing_room_time и ex_hearing_judge_time (отчёт этапа 2, раздел 6).
-- Участниками становятся лица дела, у которых роль действует на дату заседания;
-- им создаются уведомления. Возвращает идентификатор заседания.
CREATE OR REPLACE FUNCTION fn_plan_hearing(
    p_case_id bigint,
    p_judge_id bigint,
    p_courtroom_id bigint,
    p_starts_at timestamptz,
    p_ends_at timestamptz,
    p_created_by bigint
)
RETURNS bigint
LANGUAGE plpgsql AS $$
DECLARE
    v_hearing_id bigint;
BEGIN
    IF p_starts_at <= now() THEN
        RAISE EXCEPTION 'Новое заседание должно быть назначено на будущее время';
    END IF;
    IF NOT EXISTS (
        SELECT 1
          FROM employees e
          JOIN employee_roles er ON er.employee_id = e.employee_id
          JOIN roles r ON r.role_id = er.role_id
         WHERE e.employee_id = p_created_by
           AND e.is_active
           AND r.code IN ('COURT_CLERK', 'ADMIN')
    ) THEN
        RAISE EXCEPTION 'Планировать заседание может секретарь суда или администратор';
    END IF;

    INSERT INTO hearings (case_id, judge_id, courtroom_id, starts_at, ends_at, created_by)
    VALUES (p_case_id, p_judge_id, p_courtroom_id, p_starts_at, p_ends_at, p_created_by)
    RETURNING hearing_id INTO v_hearing_id;

    -- Одно лицо может быть связано с делом несколькими ролями: в заседание оно попадает один раз
    INSERT INTO hearing_participants (hearing_id, person_id, notification_required)
    SELECT v_hearing_id, cp.person_id, true
      FROM case_persons cp
     WHERE cp.case_id = p_case_id
       AND cp.valid_from <= p_starts_at::date
       AND (cp.valid_to IS NULL OR cp.valid_to >= p_starts_at::date)
    ON CONFLICT DO NOTHING;

    -- Уведомления участникам о назначенном заседании
    INSERT INTO notifications (hearing_id, recipient_person_id, subject, body, channel)
    SELECT v_hearing_id, hp.person_id,
           'Назначено судебное заседание',
           'Заседание назначено на ' || to_char(p_starts_at, 'YYYY-MM-DD HH24:MI TZH:TZM'),
           'in_app'
      FROM hearing_participants hp
     WHERE hp.hearing_id = v_hearing_id
       AND hp.notification_required;

    RETURN v_hearing_id;
END;
$$;

-- Регистрирует итоговый приговор (FR-19). Проверяет роль судьи, единственность итогового
-- решения и дату. Затем завершает дело, создаёт архивную запись с уникальным номером
-- и переводит дело в архив. Возвращает идентификатор приговора.
CREATE OR REPLACE FUNCTION fn_record_verdict(
    p_case_id bigint,
    p_judge_id bigint,
    p_verdict_date date,
    p_outcome varchar,
    p_summary text,
    p_penalty_description text DEFAULT NULL,
    p_imprisonment_months integer DEFAULT NULL,
    p_effective_date date DEFAULT NULL,
    p_document_path varchar DEFAULT NULL
)
RETURNS bigint
LANGUAGE plpgsql AS $$
DECLARE
    v_verdict_id bigint;
    v_status_id bigint;
    v_archive_status_id bigint;
    v_archive_number varchar(40);
BEGIN
    IF NOT EXISTS (
        SELECT 1
          FROM employee_roles er
          JOIN roles r ON r.role_id = er.role_id
         WHERE er.employee_id = p_judge_id
           AND r.code = 'JUDGE'
    ) THEN
        RAISE EXCEPTION 'Итоговое решение может зарегистрировать только судья';
    END IF;
    IF EXISTS (SELECT 1 FROM verdicts WHERE case_id = p_case_id AND is_final) THEN
        RAISE EXCEPTION 'Для дела уже зарегистрирован итоговый приговор';
    END IF;
    IF p_verdict_date > CURRENT_DATE THEN
        RAISE EXCEPTION 'Дата приговора не может быть в будущем';
    END IF;

    INSERT INTO verdicts (
        case_id, judge_id, verdict_date, outcome, penalty_description,
        imprisonment_months, summary, is_final, effective_date, document_path
    ) VALUES (
        p_case_id, p_judge_id, p_verdict_date, p_outcome, p_penalty_description,
        p_imprisonment_months, p_summary, true, p_effective_date, p_document_path
    ) RETURNING verdict_id INTO v_verdict_id;

    -- Дело завершено (переход разрешает триггер статусов: итоговый приговор уже есть)
    SELECT status_id INTO v_status_id FROM case_statuses WHERE code = 'completed';
    UPDATE criminal_cases SET status_id = v_status_id WHERE case_id = p_case_id;

    -- Архивная запись подписывает судья, зарегистрировавший приговор
    v_archive_number := 'ARC-' || to_char(CURRENT_DATE, 'YYYY') || '-' ||
                        lpad(nextval('archive_number_seq')::text, 6, '0');
    INSERT INTO archive_records (case_id, verdict_id, archive_number, archived_by, annotation)
    VALUES (p_case_id, v_verdict_id, v_archive_number, p_judge_id, p_summary);

    -- Дело в архиве (для перехода нужна запись архива — она только что создана)
    SELECT status_id INTO v_archive_status_id FROM case_statuses WHERE code = 'archived';
    UPDATE criminal_cases SET status_id = v_archive_status_id WHERE case_id = p_case_id;

    RETURN v_verdict_id;
END;
$$;

-- Поиск по архиву: статья, судья, результат, год. Два последних параметра — срок
-- наказания в месяцах — необязательные и добавлены под FR-20; вызов с четырьмя
-- аргументами, как в примерах отчёта этапа 2, работает по-прежнему.
DROP FUNCTION IF EXISTS fn_search_archive(varchar, bigint, varchar, integer);

CREATE OR REPLACE FUNCTION fn_search_archive(
    p_article_code varchar DEFAULT NULL,
    p_judge_id     bigint DEFAULT NULL,
    p_outcome      varchar DEFAULT NULL,
    p_year         integer DEFAULT NULL,
    p_min_months   integer DEFAULT NULL,
    p_max_months   integer DEFAULT NULL
)
RETURNS TABLE (
    archive_number      varchar,
    case_number         varchar,
    article_code        varchar,
    verdict_date        date,
    outcome             varchar,
    imprisonment_months integer,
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

-- Отмечает просроченные сроки и создаёт уведомления ответственным следователям
-- без повторной отправки по тому же сроку (FR-06: напоминание за 3 дня и нарушение срока).
CREATE OR REPLACE PROCEDURE pr_generate_deadline_notifications(p_as_of timestamptz DEFAULT now())
LANGUAGE plpgsql AS $$
BEGIN
    UPDATE case_deadlines
       SET status = 'overdue'
     WHERE status = 'open'
       AND due_at < p_as_of;

    -- Напоминание: срок наступает в течение 3 дней. Один раз на пару (срок, следователь)
    INSERT INTO notifications (deadline_id, recipient_employee_id, subject, body, channel)
    SELECT d.deadline_id,
           c.investigator_id,
           'Приближается процессуальный срок',
           d.description || '. Срок: ' || to_char(d.due_at, 'DD.MM.YYYY HH24:MI'),
           'in_app'
      FROM case_deadlines d
      JOIN criminal_cases c ON c.case_id = d.case_id
     WHERE d.status = 'open'
       AND d.due_at <= p_as_of + interval '3 days'
       AND NOT EXISTS (
            SELECT 1
              FROM notifications n
             WHERE n.deadline_id = d.deadline_id
               AND n.recipient_employee_id = c.investigator_id
               AND n.subject = 'Приближается процессуальный срок');

    -- Нарушение срока: на первом запуске после истечения срока, то есть в день просрочки.
    -- Один раз на пару (срок, следователь)
    INSERT INTO notifications (deadline_id, recipient_employee_id, subject, body, channel)
    SELECT d.deadline_id,
           c.investigator_id,
           'Нарушен процессуальный срок',
           d.description || '. Срок: ' || to_char(d.due_at, 'DD.MM.YYYY HH24:MI'),
           'in_app'
      FROM case_deadlines d
      JOIN criminal_cases c ON c.case_id = d.case_id
     WHERE d.status = 'overdue'
       AND NOT EXISTS (
            SELECT 1
              FROM notifications n
             WHERE n.deadline_id = d.deadline_id
               AND n.recipient_employee_id = c.investigator_id
               AND n.subject = 'Нарушен процессуальный срок');
END;
$$;
