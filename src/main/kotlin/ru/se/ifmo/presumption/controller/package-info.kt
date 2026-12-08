/**
 * Уровень представления: REST-контроллеры `/api` и поток SSE.
 *
 * Контроллеры тонкие: приняли DTO, вызвали сервис, вернули DTO.
 * SQL и обращений к репозиториям или EntityManager здесь нет (NFR-02).
 * Каждый метод описан для Swagger: `@Operation` даёт краткое пояснение операции.
 * Статические страницы лежат в `src/main/resources/static` и обращаются сюда из JavaScript.
 */
package ru.se.ifmo.presumption.controller
