package ru.se.ifmo.presumption.config

import io.swagger.v3.oas.models.OpenAPI
import io.swagger.v3.oas.models.info.Info
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.scheduling.annotation.EnableScheduling

/** Включает фоновые задачи: напоминания по срокам и контроль срока хранения. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
class SchedulingConfig

/** Общее описание REST API, которое показывает Swagger UI. */
@Configuration(proxyBeanMethods = false)
class OpenApiConfig {

    @Bean
    /** Название, версия и пояснение к API, которые видит Swagger UI. */
    fun presumptionOpenApi(): OpenAPI = OpenAPI()
        .info(
            Info()
                .title("Presumption API")
                .version("0.0.1")
                .description(
                    "Информационная система сопровождения уголовных дел и судебных процедур. " +
                        "Вход: POST /api/auth/login — после него сессия действует и для этого интерфейса. " +
                        "Изменяющие запросы требуют CSRF-токен: cookie XSRF-TOKEN возвращается заголовком X-XSRF-TOKEN.",
                ),
        )
}
