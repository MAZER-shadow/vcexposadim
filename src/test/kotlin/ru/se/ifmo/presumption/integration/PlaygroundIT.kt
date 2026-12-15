package ru.se.ifmo.presumption.integration

import liquibase.integration.spring.SpringLiquibase
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.core.io.DefaultResourceLoader
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource
import javax.sql.DataSource
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.testcontainers.postgresql.PostgreSQLContainer
import ru.se.ifmo.presumption.support.IntegrationTest
import java.sql.DriverManager

/**
 * Большое наполнение базы (миграция 010, контекст `playground`): накатывается без ошибок
 * поверх готовой базы с демонстрационной сценой, даёт заявленные объёмы и не трогает
 * ни сцену, ни то, что успели сделать в интерфейсе до наката.
 *
 * Отдельная база нужна, чтобы наполнение не мешало остальным сценариям — они работают
 * с той же схемой без контекста playground. Наполнение привязано к дате наката, поэтому
 * проверяются соотношения и пределы, а не точные времена.
 */
@IntegrationTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PlaygroundIT {

    @Autowired
    private lateinit var postgres: PostgreSQLContainer

    @Autowired
    private lateinit var mainJdbc: JdbcTemplate

    private lateinit var playground: JdbcTemplate
    private val database = "presumption_playground"

    /**
     * Создаёт отдельную базу и повторяет путь пользователя: база уже поднята в профиле demo,
     * в интерфейсе успели добавить зал, затем приложение запустили профилем playground.
     */
    @BeforeAll
    fun migratePlaygroundDatabase() {
        adminStatement("DROP DATABASE IF EXISTS $database WITH (FORCE)")
        adminStatement("CREATE DATABASE $database")

        val dataSource = DriverManagerDataSource(jdbcUrlOf(database), postgres.username, postgres.password)
        migrate(dataSource, "default,demo")
        JdbcTemplate(dataSource).update(
            "INSERT INTO courtrooms (name, location, capacity) VALUES ('Зал № 305', 'Главный корпус, 3 этаж', 20)",
        )
        migrate(dataSource, "default,demo,playground")
        playground = JdbcTemplate(dataSource)
    }

    /** Накатывает мастер-ченджлог с заданными контекстами — так его применяет приложение при старте. */
    private fun migrate(source: DataSource, contexts: String) {
        SpringLiquibase().apply {
            dataSource = source
            changeLog = "classpath:db/changelog/db.changelog-master.yaml"
            this.contexts = contexts
            setResourceLoader(DefaultResourceLoader())
            afterPropertiesSet()
        }
    }

    /** Убирает отдельную базу: общий сервер продолжают использовать остальные сценарии. */
    @AfterAll
    fun dropPlaygroundDatabase() {
        if (::playground.isInitialized) adminStatement("DROP DATABASE IF EXISTS $database WITH (FORCE)")
    }

    @Test
    fun casesPassThroughStagesAndTheDemoSceneStaysIntact() {
        val byStage = counts(
            """
            SELECT s.code, count(*) FROM criminal_cases c
              JOIN case_statuses s ON s.status_id = c.status_id
             WHERE c.case_number LIKE 'PL-%' GROUP BY s.code
            """.trimIndent(),
        )

        assertEquals(1000, byStage.values.sum(), "дел наполнения")
        assertEquals(200, byStage["archived"], "архивные дела наполнения")
        assertTrue(
            byStage.keys.containsAll(listOf("registered", "investigation", "transferred_to_court", "hearing")),
            "в наполнении есть дела на каждой стадии: $byStage",
        )

        // итоговый приговор есть ровно у архивных дел наполнения
        val archivedWithoutVerdict = number(
            "SELECT count(*) FROM criminal_cases c " +
                "  JOIN case_statuses s ON s.status_id = c.status_id AND s.code = 'archived' " +
                "  LEFT JOIN verdicts v ON v.case_id = c.case_id AND v.is_final " +
                " WHERE c.case_number LIKE 'PL-%' AND v.verdict_id IS NULL",
        )
        val verdictOutsideArchive = number(
            "SELECT count(*) FROM verdicts v " +
                "  JOIN criminal_cases c ON c.case_id = v.case_id " +
                "  JOIN case_statuses s ON s.status_id = c.status_id " +
                " WHERE c.case_number LIKE 'PL-%' AND s.code <> 'archived'",
        )
        assertEquals(0L, archivedWithoutVerdict, "архивное дело без приговора")
        assertEquals(0L, verdictOutsideArchive, "приговор у дела вне архива")

        // демонстрационная сцена профиля demo — та же, что описана в docs/Демо-интерфейс.md
        val ivanovCases = texts(
            "SELECT c.case_number FROM criminal_cases c " +
                "  JOIN employees e ON e.employee_id = c.investigator_id " +
                " WHERE e.login = 'ivanov' ORDER BY c.case_number",
        )
        assertEquals(listOf("P-2026-001", "P-2026-002", "P-2026-003"), ivanovCases, "дела Иванова — только сцена показа")

        val firstArchive = text(
            "SELECT ar.archive_number || ' ' || v.outcome FROM archive_records ar " +
                "  JOIN criminal_cases c ON c.case_id = ar.case_id " +
                "  JOIN verdicts v ON v.verdict_id = ar.verdict_id " +
                " WHERE c.case_number = 'P-2026-003'",
        )
        assertEquals("ARC-2026-000001 acquittal", firstArchive, "оправдательный приговор по делу P-2026-003")

        val demoAssignments = texts(
            "SELECT e.login || ':' || count(*) FROM prosecutor_assignments pa " +
                "  JOIN employees e ON e.employee_id = pa.prosecutor_id " +
                " WHERE e.login IN ('petrov', 'sidorov') GROUP BY e.login ORDER BY e.login",
        )
        assertEquals(listOf("petrov:1", "sidorov:1"), demoAssignments, "нагрузка прокуроров сцены показа")
    }

    @Test
    fun everyRoleGetsListsLongerThanAPage() {
        val casesPerInvestigator = numbers(
            "SELECT count(*) FROM criminal_cases c " +
                "  JOIN employees e ON e.employee_id = c.investigator_id " +
                " WHERE c.case_number LIKE 'PL-%' GROUP BY e.employee_id",
        )
        assertEquals(40, casesPerInvestigator.size, "следователей с делами")
        assertTrue(casesPerInvestigator.all { it == 25L }, "по 25 дел на следователя: $casesPerInvestigator")

        val prosecutorLoad = numbers(
            "SELECT count(*) FROM prosecutor_assignments pa " +
                "  JOIN employees e ON e.employee_id = pa.prosecutor_id " +
                " WHERE e.login ~ '^pro-[0-9]{2}$' AND e.is_active AND pa.ended_at IS NULL GROUP BY pa.prosecutor_id",
        )
        assertTrue(prosecutorLoad.size >= 25, "прокуроров с назначениями: ${prosecutorLoad.size}")
        assertTrue(prosecutorLoad.all { it in 20..40 }, "нагрузка прокуроров в пределах лимита: $prosecutorLoad")

        // уведомления сотрудников: у судей и секретарей их больше страницы
        val leastNotificationsByRole = counts(
            """
            SELECT r.code, min(x.n) FROM (
                SELECT un.recipient_employee_id, count(*) AS n
                  FROM user_notification un
                  JOIN employees e ON e.employee_id = un.recipient_employee_id
                 WHERE e.login ~ '^(judge|clerk)-[0-9]{2}$'
                 GROUP BY un.recipient_employee_id
            ) x
              JOIN employee_roles er ON er.employee_id = x.recipient_employee_id
              JOIN roles r ON r.role_id = er.role_id
             GROUP BY r.code
            """.trimIndent(),
        )
        assertTrue((leastNotificationsByRole["JUDGE"] ?: 0) > 20, "уведомлений судье: $leastNotificationsByRole")
        assertTrue((leastNotificationsByRole["COURT_CLERK"] ?: 0) > 20, "уведомлений секретарю: $leastNotificationsByRole")

        // лица, которые встречаются часто: список дел лица длиннее страницы
        val frequentCases = number(
            "SELECT min(n) FROM (SELECT cp.person_id, count(DISTINCT cp.case_id) AS n FROM case_persons cp " +
                "  JOIN persons p ON p.person_id = cp.person_id " +
                " WHERE p.email ~ '^person-00(0[1-9]|1[0-5])@example\\.test$' GROUP BY cp.person_id) x",
        )
        assertTrue(frequentCases > 20, "дел у частого лица: $frequentCases")

        // большие дела: на каждой вкладке карточки больше страницы
        val bigCases = playground.queryForList(
            """
            SELECT c.case_number,
                   (SELECT count(DISTINCT cp.person_id) FROM case_persons cp WHERE cp.case_id = c.case_id) AS persons,
                   (SELECT count(*) FROM case_deadlines d WHERE d.case_id = c.case_id) AS deadlines,
                   (SELECT count(*) FROM evidences ev WHERE ev.case_id = c.case_id) AS evidences,
                   (SELECT count(*) FROM hearings h WHERE h.case_id = c.case_id) AS hearings
              FROM criminal_cases c
             WHERE c.case_number ~ '^PL-[0-9]{4}-(0250|0500|0750|1000)$'
            """.trimIndent(),
        )
        assertEquals(4, bigCases.size, "больших дел")
        bigCases.forEach { row ->
            val counts = listOf("persons", "deadlines", "evidences", "hearings").map { (row[it] as Long).toInt() }
            assertTrue(counts.all { it > 20 }, "в большом деле ${row["case_number"]} по вкладкам: $counts")
        }
    }

    @Test
    fun hearingsKeepTheScheduleAndStage2Rules() {
        val overlaps = number(
            """
            SELECT count(*) FROM hearings a
              JOIN hearings b ON a.hearing_id < b.hearing_id
             WHERE a.status <> 'cancelled' AND b.status <> 'cancelled'
               AND (a.courtroom_id = b.courtroom_id OR a.judge_id = b.judge_id)
               AND tstzrange(a.starts_at, a.ends_at, '[)') && tstzrange(b.starts_at, b.ends_at, '[)')
            """.trimIndent(),
        )
        assertEquals(0L, overlaps, "заседания, пересекающиеся по залу или судье")

        val future = number(
            "SELECT count(*) FROM hearings h JOIN criminal_cases c ON c.case_id = h.case_id " +
                " WHERE c.case_number LIKE 'PL-%' AND h.starts_at > now()",
        )
        val past = number(
            "SELECT count(*) FROM hearings h JOIN criminal_cases c ON c.case_id = h.case_id " +
                " WHERE c.case_number LIKE 'PL-%' AND h.starts_at <= now()",
        )
        assertTrue(future in 100..400, "будущих заседаний наполнения: $future")
        assertTrue(past > 300, "прошедших заседаний наполнения: $past")

        // правила, которые обеспечивают функции этапа 2: судья — судья, зал — из наполнения,
        // назначил руководитель прокуратуры
        val wrongJudge = number(
            "SELECT count(*) FROM hearings h " +
                " WHERE NOT EXISTS (SELECT 1 FROM employee_roles er JOIN roles r ON r.role_id = er.role_id " +
                "                   WHERE er.employee_id = h.judge_id AND r.code = 'JUDGE')",
        )
        val wrongRoom = number(
            "SELECT count(*) FROM hearings h JOIN criminal_cases c ON c.case_id = h.case_id " +
                "  JOIN courtrooms cr ON cr.courtroom_id = h.courtroom_id " +
                " WHERE c.case_number LIKE 'PL-%' AND cr.name !~ '^Зал № 3[0-9]{2}$'",
        )
        val assignedNotByHead = number(
            "SELECT count(*) FROM prosecutor_assignments pa JOIN criminal_cases c ON c.case_id = pa.case_id " +
                " WHERE c.case_number LIKE 'PL-%' AND NOT EXISTS (" +
                "   SELECT 1 FROM employee_roles er JOIN roles r ON r.role_id = er.role_id " +
                "    WHERE er.employee_id = pa.assigned_by AND r.code = 'PROSECUTOR_HEAD')",
        )
        assertEquals(0L, wrongJudge, "заседание ведёт не судья")
        assertEquals(0L, wrongRoom, "заседание не в зале наполнения")
        assertEquals(0L, assignedNotByHead, "назначение выполнено не руководителем прокуратуры")

        // аудит дел подписан следователем: в журнале у записей о регистрации есть исполнитель
        val anonymousInserts = number(
            "SELECT count(*) FROM audit_log a " +
                "  JOIN criminal_cases c ON c.case_id = a.entity_id AND c.case_number LIKE 'PL-%' " +
                " WHERE a.entity_name = 'criminal_cases' AND a.action_code = 'INSERT' AND a.employee_id IS NULL",
        )
        assertEquals(0L, anonymousInserts, "запись журнала о регистрации дела без исполнителя")
    }

    @Test
    fun appliesOnTopOfAnExistingDemoDatabase() {
        // зал, созданный в интерфейсе до наката, не тронут и в расписании наполнения не участвует
        val userRoom = playground.queryForMap(
            "SELECT cr.capacity, cr.location, (SELECT count(*) FROM hearings h WHERE h.courtroom_id = cr.courtroom_id) AS hearings " +
                "FROM courtrooms cr WHERE cr.name = 'Зал № 305'",
        )
        assertEquals(20, (userRoom["capacity"] as Number).toInt(), "вместимость зала пользователя")
        assertEquals("Главный корпус, 3 этаж", userRoom["location"], "расположение зала пользователя")
        assertEquals(0L, (userRoom["hearings"] as Number).toLong(), "заседаний наполнения в зале пользователя")

        val generatedRooms = number(
            "SELECT count(*) FROM courtrooms WHERE name ~ '^Зал № 3[0-9]{2}$' AND name <> 'Зал № 305'",
        )
        assertEquals(5L, generatedRooms, "залов наполнения: зал с занятым названием пропущен")

        // каждый changeset выполнен один раз и со своим контекстом
        val recorded = texts(
            "SELECT id || ':' || contexts FROM databasechangelog " +
                " WHERE id IN ('0007-demo-data', '0010-playground-data') ORDER BY id",
        )
        assertEquals(
            listOf("0007-demo-data:demo", "0010-playground-data:playground"),
            recorded,
            "записи журнала миграций",
        )
    }

    @Test
    fun generatedAccountsUseTheDemoPassword() {
        val hashes = texts(
            "SELECT DISTINCT password_hash FROM employees WHERE login ~ '^(inv|pro|head|judge|clerk|ev|adm2)-[0-9]{2}$'",
        )
        assertEquals(1, hashes.size, "у сотрудников наполнения один хеш пароля")
        assertTrue(BCryptPasswordEncoder().matches("demo", hashes.single()), "пароль сотрудников наполнения — demo")

        val blocked = texts("SELECT login FROM employees WHERE NOT is_active ORDER BY login")
        assertEquals(listOf("ev-05", "inv-30", "pro-19"), blocked, "заблокированные сотрудники наполнения")
    }

    @Test
    fun playgroundContextIsOffByDefault() {
        val recorded = text("SELECT contexts FROM databasechangelog WHERE id = '0010-playground-data'")
        assertTrue(recorded.contains("playground"), "контекст changeset наполнения: $recorded")

        // общая база тестов накатывается без контекста playground: в ней нет ни наполнения,
        // ни записи о changeset
        val inMain = mainJdbc.queryForObject("SELECT count(*) FROM criminal_cases WHERE case_number LIKE 'PL-%'", Long::class.java)
        val changesetInMain =
            mainJdbc.queryForObject("SELECT count(*) FROM databasechangelog WHERE id = '0010-playground-data'", Long::class.java)
        assertEquals(0L, inMain, "дел наполнения в базе без контекста playground")
        assertEquals(0L, changesetInMain, "changeset наполнения выполнялся в базе без контекста playground")
    }

    /** Выполняет команду администратора сервера — создание и удаление баз — в базе контейнера по умолчанию. */
    private fun adminStatement(sql: String) {
        Class.forName("org.postgresql.Driver")
        DriverManager.getConnection(jdbcUrlOf(postgres.databaseName), postgres.username, postgres.password).use { connection ->
            connection.createStatement().use { it.execute(sql) }
        }
    }

    /** Адрес заданной базы того же сервера, что и у общей тестовой базы: меняется только имя базы. */
    private fun jdbcUrlOf(name: String): String {
        val parts = requireNotNull(Regex("^(jdbc:postgresql://[^/]+/)[^?]*(\\?.*)?$").matchEntire(postgres.jdbcUrl))
        return parts.groupValues[1] + name + parts.groupValues[2]
    }

    /** Первое число, которое вернул запрос; ноль, если запрос ничего не вернул. */
    private fun number(sql: String): Long = playground.queryForObject(sql, Long::class.java) ?: 0L

    /** Первая строка, которую вернул запрос; пустая, если запрос ничего не вернул. */
    private fun text(sql: String): String = playground.queryForObject(sql, String::class.java) ?: ""

    /** Первый столбец запроса — список чисел. */
    private fun numbers(sql: String): List<Long> = playground.queryForList(sql, Long::class.java).map { requireNotNull(it) }

    /** Первый столбец запроса — список строк. */
    private fun texts(sql: String): List<String> = playground.queryForList(sql, String::class.java).map { requireNotNull(it) }

    /** Запрос «ключ, число» — карта «значение первого столбца → число во втором». */
    private fun counts(sql: String): Map<String, Int> {
        val result = mutableMapOf<String, Int>()
        playground.query(sql) { rs, _ -> result[rs.getString(1)] = rs.getInt(2) }
        return result
    }
}
