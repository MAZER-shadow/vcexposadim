package ru.se.ifmo.presumption.support

import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.context.annotation.Bean
import org.testcontainers.postgresql.PostgreSQLContainer

/**
 * PostgreSQL для интеграционных тестов.
 *
 * Контейнер объявлен бином и подключён к источнику данных, поэтому:
 *  - поднимается один раз на все тестовые классы с общим контекстом Spring;
 *  - настройки подключения приложение берёт из контейнера само.
 *
 * Подключается аннотацией `@Import(PostgresTestConfig::class)` на тестовом классе.
 */
@TestConfiguration(proxyBeanMethods = false)
class PostgresTestConfig {

    @Bean(initMethod = "start", destroyMethod = "stop")
    @ServiceConnection
    fun postgres(): PostgreSQLContainer = PostgreSQLContainer("postgres:16-alpine")
}
