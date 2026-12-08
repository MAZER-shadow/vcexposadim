/**
 * Конфигурация Spring Boot.
 *
 *  - `SecurityConfig` — правила доступа: сессия, CSRF, открытые адреса со статикой и Swagger;
 *  - `ActorDataSourceConfig` и `ActorAwareDataSource` — каждое соединение с базой получает
 *    идентификатор сотрудника (`app.employee_id`), чтобы триггеры знали, кто выполняет операцию;
 *  - `AppProperties` — настройки приложения (хранилище файлов, начальный администратор, демо-режим);
 *  - `ApplicationConfig` — планировщик задач и общее описание API для Swagger.
 */
package ru.se.ifmo.presumption.config
