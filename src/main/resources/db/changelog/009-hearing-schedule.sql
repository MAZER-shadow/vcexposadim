-- Расписание заседаний (отчёт этапа 2, раздел 6): два ограничения EXCLUDE USING gist.
--
-- Для новой базы ограничения создаёт 001-schema.sql вместе с таблицей hearings.
-- Этот файл нужен базам, созданным до того, как ограничения вернули в схему:
-- он добавляет их, если их ещё нет, и выполняется без ошибок, если они уже есть.

CREATE EXTENSION IF NOT EXISTS btree_gist;

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ex_hearing_room_time') THEN
        ALTER TABLE hearings
            ADD CONSTRAINT ex_hearing_room_time EXCLUDE USING gist
                (courtroom_id WITH =, tstzrange(starts_at, ends_at, '[)') WITH &&)
                WHERE (status <> 'cancelled');
    END IF;

    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ex_hearing_judge_time') THEN
        ALTER TABLE hearings
            ADD CONSTRAINT ex_hearing_judge_time EXCLUDE USING gist
                (judge_id WITH =, tstzrange(starts_at, ends_at, '[)') WITH &&)
                WHERE (status <> 'cancelled');
    END IF;
END;
$$;
