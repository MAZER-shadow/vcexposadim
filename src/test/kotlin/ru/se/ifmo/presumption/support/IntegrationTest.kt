package ru.se.ifmo.presumption.support

import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.test.context.ActiveProfiles

/**
 * Общая настройка интеграционных тестов.
 *
 * Поднимает приложение целиком на настоящем PostgreSQL из Testcontainers:
 * при каждом запуске применяются миграции, срабатывают триггеры и функции этапа 2.
 * Профиль `test` выключает фоновые задачи и слушатель уведомлений, чтобы они
 * не мешали сценариям. MockMvc проверяет HTTP-слой: вход, CSRF и Swagger.
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(PostgresTestConfig::class)
annotation class IntegrationTest
