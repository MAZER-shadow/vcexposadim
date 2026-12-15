package ru.se.ifmo.presumption.bootstrap

import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.context.annotation.Profile
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import ru.se.ifmo.presumption.config.AppProperties
import ru.se.ifmo.presumption.repository.EmployeeRepository

/**
 * Проставляет настоящие пароли демонстрационным учётным записям (профили `demo` и `playground`).
 *
 * В миграции 007 хеши — заглушки: отчёт этапа 2 требует, чтобы настоящие BCrypt-хеши
 * формировались на серверной стороне. Пароль один для всех, задан в `app.demo.password`.
 * Сотрудники большого наполнения (миграция 010) уже несут настоящий хеш и здесь не нужны.
 */
@Component
@Profile("demo", "playground")
class DemoAccountInitializer(
    private val properties: AppProperties,
    private val employees: EmployeeRepository,
    private val passwordEncoder: PasswordEncoder,
) : ApplicationRunner {

    /** Логины демо-сцены: по одному сотруднику на роль. */
    private val demoLogins = listOf("ivanov", "petrov", "sidorov", "smirnova", "kuznetsov", "orlova", "volkov", "admin")

    /** Для каждой демо-записи с заглушкой вместо хеша ставит настоящий BCrypt-хеш. */
    @Transactional
    override fun run(args: ApplicationArguments) {
        if (!properties.demo.enabled) return

        val hash = passwordEncoder.encode(properties.demo.password) ?: error("Не удалось вычислить хеш пароля")
        demoLogins.forEach { login ->
            val employee = employees.findByLogin(login) ?: return@forEach
            if (!isBcryptHash(employee.passwordHash)) {
                employee.passwordHash = hash
            }
        }
    }

    /** Выглядит ли строка как настоящий BCrypt-хеш, а не как заглушка из миграции. */
    private fun isBcryptHash(value: String): Boolean =
        Regex("""^\$2[aby]\$\d{2}\$[./A-Za-z0-9]{53}$""").matches(value)
}
