package ru.se.ifmo.presumption.config

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * Настройки самого приложения (префикс `app`). Значения по умолчанию рассчитаны
 * на локальную разработку; на сервере задаются переменными окружения:
 * `APP_STORAGE_ROOT`, `APP_ADMIN_LOGIN`, `APP_ADMIN_PASSWORD`.
 */
@ConfigurationProperties(prefix = "app")
data class AppProperties(
    /** Файловое хранилище. */
    val storage: Storage = Storage(),

    /** Начальный администратор: создаётся при первом старте на пустой базе. */
    val admin: Admin = Admin(),

    /** Демонстрационный режим (профиль `demo`). */
    val demo: Demo = Demo(),
) {

    /** Корень файлового хранилища: скан-копии и документы, в базе — только метаданные. */
    data class Storage(
        val root: String = "./storage",
    )

    /** Учётная запись администратора для первого запуска. */
    data class Admin(
        val login: String = "admin",
        val password: String = "admin",
        val lastName: String = "Администратор",
        val firstName: String = "Системы",
        val middleName: String? = null,
    )

    /** Настройки демонстрационных учётных записей из миграции 007. */
    data class Demo(
        /** Включён ли демонстрационный режим: проставить пароли демо-учётным записям. */
        val enabled: Boolean = false,

        /** Один пароль для всех демо-учётных записей: ivanov, petrov, sidorov, smirnova, kuznetsov, orlova, volkov, admin. */
        val password: String = "demo",
    )
}
