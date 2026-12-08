package ru.se.ifmo.presumption

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.context.properties.ConfigurationPropertiesScan
import org.springframework.boot.runApplication

/**
 * Точка входа «Presumption».
 *
 * Приложение — монолит: REST API, Swagger UI, статический фронтенд (src/main/resources/static),
 * бизнес-логика и доступ к PostgreSQL в одном исполняемом JAR.
 * Схему БД при старте накатывает Liquibase (db/changelog).
 */
@SpringBootApplication
@ConfigurationPropertiesScan
class PresumptionApplication

/** Точка входа: запускает Spring Boot со встроенным Tomcat. */
fun main(args: Array<String>) {
    runApplication<PresumptionApplication>(*args)
}
