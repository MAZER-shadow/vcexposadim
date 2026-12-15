package ru.se.ifmo.presumption.integration

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import ru.se.ifmo.presumption.support.IntegrationTest
import javax.sql.DataSource

/**
 * Поднимает приложение целиком на настоящем PostgreSQL.
 *
 * Проверяет то, на чём держатся остальные тесты: источник данных подключён к контейнеру,
 * Liquibase прочитал мастер-ченджлог и создал в пустой базе схему этапа 2, а Hibernate
 * в режиме `validate` принял маппинг всех сущностей.
 */
@IntegrationTest
class ApplicationIT {

    @Autowired
    private lateinit var dataSource: DataSource

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    @Test
    fun applicationStartsOnContainerDatabaseWithMigrationsApplied() {
        dataSource.connection.use { connection ->
            assertTrue(connection.metaData.databaseProductName.contains("PostgreSQL"))
        }
        // Восемь changeset базовой схемы выполнены; седьмой (демо-данные) ждёт контекста demo
        assertEquals(8L, count("select count(*) from databasechangelog"), "базовые changeset выполнены")
        assertEquals(0L, count("select count(*) from databasechangelog where id = '0007-demo-data'"), "демо-данные без контекста demo не накатываются")
    }

    @Test
    fun schemaOfStageTwoIsInPlace() {
        // 26 таблиц отчёта этапа 2 и три добавленные
        val tables = count(
            """
            select count(*) from information_schema.tables
             where table_schema = 'public' and table_type = 'BASE TABLE'
               and table_name <> 'databasechangelog' and table_name <> 'databasechangeloglock'
            """.trimIndent(),
        )
        assertEquals(29L, tables)

        // Шесть прикладных функций и процедура (раздел 8 отчёта этапа 2)
        val functions = count(
            """
            select count(*) from pg_proc p join pg_namespace n on n.oid = p.pronamespace
             where n.nspname = 'public'
               and p.proname in ('fn_recommend_prosecutor', 'fn_assign_prosecutor', 'fn_transfer_evidence',
                                 'fn_plan_hearing', 'fn_record_verdict', 'fn_search_archive')
            """.trimIndent(),
        )
        assertEquals(6L, functions)
        assertEquals(1L, count("select count(*) from pg_proc where proname = 'pr_generate_deadline_notifications'"))

        // Триггеры раздела 6 отчёта этапа 2, включая protect_transfer_history
        val triggerNames = jdbc.queryForList("select tgname from pg_trigger where not tgisinternal", String::class.java)
        assertTrue(
            triggerNames.containsAll(
                listOf(
                    "trg_case_status_check", "trg_case_status_history", "protect_transfer_history",
                    "trg_verdict_check", "trg_archive_record_check", "trg_audit_protect",
                ),
            ),
            "триггеры этапа 2 на месте",
        )
        assertEquals(14, triggerNames.size, "число триггеров")

        // Расписание заседаний (раздел 6 отчёта этапа 2): два ограничения EXCLUDE.
        // Слот «зал или судья и время» кодирует функция fn_hearing_slot, поэтому
        // расширение btree_gist не нужно
        val exclusion = jdbc.queryForList(
            "select conname from pg_constraint where contype = 'x' and conrelid = 'hearings'::regclass",
            String::class.java,
        )
        assertEquals(setOf("ex_hearing_room_time", "ex_hearing_judge_time"), exclusion.toSet())
        val roomRule = jdbc.queryForObject(
            "select pg_get_constraintdef(oid) from pg_constraint where conname = 'ex_hearing_room_time' and conrelid = 'hearings'::regclass",
            String::class.java,
        )!!
        assertTrue(roomRule.contains("fn_hearing_slot(courtroom_id, starts_at, ends_at)"), roomRule)
        // Схема собрана без пакета contrib: в базе нет расширений, кроме встроенного plpgsql.
        // Какие расширения сервер может установить вообще — выводится в отчёт теста
        assertEquals(listOf("plpgsql"), jdbc.queryForList("select extname from pg_extension order by extname", String::class.java))
        val available = jdbc.queryForList("select name from pg_available_extensions order by name", String::class.java)
        println("Сервер PostgreSQL может установить расширения: ${available.joinToString()}")
        assertTrue(available.contains("plpgsql"))

        // 15 индексов раздела 9 отчёта этапа 2
        val indexNames = jdbc.queryForList("select indexname from pg_indexes where schemaname = 'public'", String::class.java)
        val reportIndexes = listOf(
            "idx_cases_status_deadline", "idx_cases_investigator", "idx_case_persons_person", "idx_prosecutor_categories_category",
            "ux_one_active_assignment", "idx_assignments_prosecutor", "idx_evidences_case", "idx_transfers_history",
            "idx_hearings_calendar", "idx_hearing_person", "idx_notifications_employee", "ux_one_final_verdict",
            "idx_verdicts_judge_date", "idx_deadlines_status_date", "idx_audit_object",
        )
        assertTrue(indexNames.containsAll(reportIndexes), "индексы раздела 9: отсутствуют ${reportIndexes - indexNames}")

        assertEquals(1L, count("select count(*) from pg_views where viewname = 'v_person_case_status'"))
    }

    @Test
    fun dictionariesAreLoaded() {
        assertEquals(7L, count("select count(*) from roles"))
        assertEquals(6L, count("select count(*) from case_statuses"))
        assertEquals(5L, count("select count(*) from procedural_roles"))
        assertEquals(5L, count("select count(*) from evidence_types"))
        assertEquals(3L, count("select count(*) from case_categories"))
        // Демо-данные без профиля demo не накатываются: демо-сотрудников из миграции 007 нет
        assertEquals(0L, count("select count(*) from employees where login in ('ivanov', 'petrov', 'smirnova', 'kuznetsov', 'orlova', 'volkov', 'admin')"))
    }

    private fun count(sql: String): Long = jdbc.queryForObject(sql, Long::class.java) ?: 0L
}
