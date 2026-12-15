-- ============================================================================
-- Presumption: расписание заседаний (отчёт этапа 2, раздел 6).
--
-- Зал и судья не могут быть заняты двумя заседаниями в одно время; отменённое
-- заседание освобождает слот; интервал [начало; окончание) полуоткрытый.
-- Правило обеспечивают два ограничения EXCLUDE USING gist:
-- ex_hearing_room_time (по залу) и ex_hearing_judge_time (по судье).
--
-- В отчёте этапа 2 они записаны как (courtroom_id WITH =, tstzrange(...) WITH &&).
-- Равенство по числу внутри индекса GiST требует расширения btree_gist, а на сервере
-- helios пакет contrib не установлен: CREATE EXTENSION btree_gist отвечает ошибкой
-- «extension "btree_gist" is not available», и установить его может только
-- администратор сервера. Поэтому расписание сделано средствами ядра PostgreSQL,
-- без расширений: функция fn_hearing_slot изображает слот числовым диапазоном
-- numrange, а диапазоны ядро индексирует методом GiST и без расширений.
--
-- Файл выполняется целиком (splitStatements: false) и переигрывается при каждом
-- изменении (runOnChange); всё в нём можно выполнять повторно:
--  - новая база: таблица hearings создана 001-schema.sql без этих ограничений,
--    здесь они добавляются;
--  - база прежней версии: ограничения на btree_gist снимаются и заменяются;
--  - база ранней версии, где ограничений не было: они добавляются.
-- ============================================================================

-- ----------------------------------------------------------------------------
-- Слот расписания: занятость зала (судьи) номером p_owner_id с p_starts_at
-- по p_ends_at — числовой диапазон
--     [номер * 10^20 + начало; номер * 10^20 + окончание),
-- время — в микросекундах с 1970 года. 10^20 больше любого времени в микросекундах
-- (до 294 276 года), поэтому диапазоны разных залов (судей) не пересекаются,
-- а одного зала (судьи) пересекаются ровно тогда, когда пересекаются интервалы.
-- ----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION fn_hearing_slot(
    p_owner_id bigint,
    p_starts_at timestamptz,
    p_ends_at timestamptz
)
RETURNS numrange
LANGUAGE sql IMMUTABLE AS $$
    SELECT numrange(p_owner_id::numeric * 100000000000000000000 + extract(epoch FROM p_starts_at) * 1000000,
                    p_owner_id::numeric * 100000000000000000000 + extract(epoch FROM p_ends_at) * 1000000, '[)');
$$;

-- ----------------------------------------------------------------------------
-- Ограничения расписания. Ограничение заменяется, только если его нет или оно ещё
-- прежнее — на btree_gist (в его определении нет fn_hearing_slot).
-- ----------------------------------------------------------------------------
DO $$
DECLARE
    v_room_rule  text;
    v_judge_rule text;
BEGIN
    SELECT pg_get_constraintdef(oid) INTO v_room_rule
      FROM pg_constraint
     WHERE conname = 'ex_hearing_room_time' AND conrelid = 'hearings'::regclass;

    IF v_room_rule IS NULL OR v_room_rule NOT LIKE '%fn_hearing_slot%' THEN
        ALTER TABLE hearings DROP CONSTRAINT IF EXISTS ex_hearing_room_time;
        ALTER TABLE hearings
            ADD CONSTRAINT ex_hearing_room_time EXCLUDE USING gist
                (fn_hearing_slot(courtroom_id, starts_at, ends_at) WITH &&)
                WHERE (status <> 'cancelled');
    END IF;

    SELECT pg_get_constraintdef(oid) INTO v_judge_rule
      FROM pg_constraint
     WHERE conname = 'ex_hearing_judge_time' AND conrelid = 'hearings'::regclass;

    IF v_judge_rule IS NULL OR v_judge_rule NOT LIKE '%fn_hearing_slot%' THEN
        ALTER TABLE hearings DROP CONSTRAINT IF EXISTS ex_hearing_judge_time;
        ALTER TABLE hearings
            ADD CONSTRAINT ex_hearing_judge_time EXCLUDE USING gist
                (fn_hearing_slot(judge_id, starts_at, ends_at) WITH &&)
                WHERE (status <> 'cancelled');
    END IF;
END;
$$;
