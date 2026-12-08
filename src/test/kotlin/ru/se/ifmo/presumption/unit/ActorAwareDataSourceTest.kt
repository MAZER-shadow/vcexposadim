package ru.se.ifmo.presumption.unit

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import ru.se.ifmo.presumption.config.ActorAwareDataSource
import java.lang.reflect.Proxy
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.SQLException
import javax.sql.DataSource

/**
 * Источник данных, передающий сотрудника в соединение с базой.
 *
 * Поиск сотрудника при первом обращении за запрос сам читает базу, то есть берёт соединение.
 * Поэтому сотрудник определяется до того, как соединение взято из пула, — иначе поток
 * держал бы одно соединение и ждал второе, и десять одновременных запросов исчерпали бы пул.
 */
class ActorAwareDataSourceTest {

    /** Выполненный оператор: текст и переданный параметр. */
    private data class Execution(val sql: String, val parameter: String?)

    /** Пул-обманка: выдаёт не больше [capacity] соединений сразу; лишний запрос — ошибка, как у настоящего пула. */
    private class FakePool(private val capacity: Int) {
        private var taken = 0
        val executions = mutableListOf<Execution>()

        /** true — установка сотрудника в сессии заканчивается ошибкой соединения. */
        var failActorSetting = false

        /** Число соединений, взятых из пула и не возвращённых. */
        val outstanding: Int
            get() = taken

        /** Отдаёт соединение, если в пуле есть свободное. */
        fun take(): Connection {
            check(taken < capacity) { "пул соединений исчерпан" }
            taken++
            val pool = this
            return Proxy.newProxyInstance(Connection::class.java.classLoader, arrayOf(Connection::class.java)) { _, method, args ->
                when (method.name) {
                    "prepareStatement" -> statement(args!![0] as String, pool)
                    "close" -> {
                        pool.taken--
                        null
                    }
                    else -> throw UnsupportedOperationException("Connection.${method.name}")
                }
            } as Connection
        }

        /** Оператор-обманка: запоминает параметр и факт выполнения. */
        private fun statement(sql: String, pool: FakePool): PreparedStatement {
            var parameter: String? = null
            return Proxy.newProxyInstance(PreparedStatement::class.java.classLoader, arrayOf(PreparedStatement::class.java)) { _, method, args ->
                when (method.name) {
                    "setString" -> {
                        parameter = args!![1] as String
                        null
                    }
                    "execute" -> {
                        pool.executions += Execution(sql, parameter)
                        if (pool.failActorSetting && sql.startsWith("SELECT set_config")) throw SQLException("соединение разорвано")
                        true
                    }
                    "close" -> null
                    else -> throw UnsupportedOperationException("PreparedStatement.${method.name}")
                }
            } as PreparedStatement
        }
    }

    /** Источник данных поверх пула-обманки. */
    private fun dataSource(pool: FakePool): DataSource =
        Proxy.newProxyInstance(DataSource::class.java.classLoader, arrayOf(DataSource::class.java)) { proxy, method, args ->
            when (method.name) {
                "getConnection" -> pool.take()
                "toString" -> "FakeDataSource"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args!![0]
                else -> throw UnsupportedOperationException("DataSource.${method.name}")
            }
        } as DataSource

    /** Сотрудники, переданные в соединения, в порядке выполнения. */
    private fun FakePool.actors(): List<String?> = executions.filter { it.sql.startsWith("SELECT set_config") }.map { it.parameter }

    @Test
    fun actorIsResolvedBeforeTheConnectionIsTaken() {
        val pool = FakePool(capacity = 1)
        lateinit var source: ActorAwareDataSource
        // поиск сотрудника сам обращается к базе — как чтение сотрудника из сессии при первом обращении за запрос
        source = ActorAwareDataSource(dataSource(pool)) {
            source.connection.use { it.prepareStatement("select 1") }
            7L
        }

        source.connection.use { it.prepareStatement("select 2") }

        // соединение поиска идёт без сотрудника, рабочее — с сотрудником; оба возвращены в пул
        assertEquals(listOf("", "7"), pool.actors())
        assertEquals(0, pool.outstanding)
    }

    @Test
    fun connectionReturnsToThePoolWhenActorCannotBeSet() {
        val pool = FakePool(capacity = 2).apply { failActorSetting = true }
        val source = ActorAwareDataSource(dataSource(pool)) { 7L }

        assertThrows(IllegalStateException::class.java) { source.connection }

        assertEquals(0, pool.outstanding, "соединение, не доставшееся вызывающему, возвращено в пул")
    }

    @Test
    fun systemGetsAnEmptyActorAndEmployeeGetsTheirId() {
        val pool = FakePool(capacity = 2)

        ActorAwareDataSource(dataSource(pool)) { null }.connection.close()
        ActorAwareDataSource(dataSource(pool)) { 42L }.connection.close()

        assertEquals(listOf("", "42"), pool.actors())
        assertEquals(0, pool.outstanding)
    }
}
