package ru.se.ifmo.presumption.support

import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.context.annotation.Bean
import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName

/**
 * PostgreSQL для интеграционных тестов.
 *
 * Контейнер объявлен бином и подключён к источнику данных, поэтому:
 *  - поднимается один раз на все тестовые классы с общим контекстом Spring;
 *  - настройки подключения приложение берёт из контейнера само.
 *
 * Подключается аннотацией `@Import(PostgresTestConfig::class)` на тестовом классе.
 *
 * Образ берётся из переменной окружения TEST_DB_IMAGE, если она задана. Так набор
 * тестов запускают и на сервере без пакета contrib, как на helios: образ собирается
 * из docker/pg-no-contrib.Dockerfile.
 */
@TestConfiguration(proxyBeanMethods = false)
class PostgresTestConfig {

    /** Образ PostgreSQL: по умолчанию официальный, другой задают переменной TEST_DB_IMAGE. */
    private val image = System.getenv("TEST_DB_IMAGE") ?: "postgres:16-alpine"

    /** Подаёт контейнер; чужой образ объявляется совместимым с postgres, иначе Testcontainers его не принимает. */
    @Bean(initMethod = "start", destroyMethod = "stop")
    @ServiceConnection
    fun postgres(): PostgreSQLContainer =
        PostgreSQLContainer(DockerImageName.parse(image).asCompatibleSubstituteFor("postgres"))
}
