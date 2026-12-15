package ru.se.ifmo.presumption.config

import jakarta.servlet.DispatcherType
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterProperties
import org.springframework.boot.web.servlet.FilterRegistrationBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.security.authentication.AuthenticationManager
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.csrf.CookieCsrfTokenRepository
import org.springframework.security.web.csrf.CsrfFilter
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler
import ru.se.ifmo.presumption.dbfn.DbErrorTranslator
import ru.se.ifmo.presumption.security.CsrfCookieFilter
import ru.se.ifmo.presumption.security.DatabaseFailureFilter
import ru.se.ifmo.presumption.security.EmployeeSessionContextRepository
import ru.se.ifmo.presumption.security.RestAccessDeniedHandler
import ru.se.ifmo.presumption.security.RestAuthenticationEntryPoint

/**
 * Правила доступа к приложению (NFR-03).
 *
 * Статические страницы, документация API и проверка здоровья открыты; всё остальное
 * требует входа. Вход — по логину и паролю через REST, после проверки создаётся сессия (FR-01).
 */
@Configuration(proxyBeanMethods = false)
@EnableWebSecurity
@EnableMethodSecurity
class SecurityConfig {

    /** Пароли хранятся только как BCrypt-хеш с индивидуальной солью (NFR-04). */
    @Bean
    fun passwordEncoder(): PasswordEncoder = BCryptPasswordEncoder()

    /**
     * Проверка логина и пароля. Берёт глобальный менеджер Spring Security:
     * он собран из службы учётных записей приложения и кодировщика паролей.
     */
    @Bean
    fun authenticationManager(configuration: AuthenticationConfiguration): AuthenticationManager =
        configuration.authenticationManager

    /**
     * Ответ JSON 503 при отказе базы для запросов к API — сам фильтр в `DatabaseFailureFilter`.
     *
     * Зарегистрирован на шаг раньше цепочки безопасности: исключение из её фильтров попадает
     * в этот фильтр, а не в Tomcat. Только для обычных запросов: повторную обработку ошибки
     * контейнером фильтр уже не встречает.
     */
    @Bean
    fun databaseFailureFilter(dbErrors: DbErrorTranslator): FilterRegistrationBean<DatabaseFailureFilter> =
        FilterRegistrationBean(DatabaseFailureFilter(dbErrors)).apply {
            order = SecurityFilterProperties.DEFAULT_FILTER_ORDER - 1
            urlPatterns = listOf("/api/*")
            setDispatcherTypes(DispatcherType.REQUEST)
        }

    /** Цепочка фильтров безопасности. */
    @Bean
    fun securityFilterChain(
        http: HttpSecurity,
        contextRepository: EmployeeSessionContextRepository,
    ): SecurityFilterChain =
        http
            // Контекст сохраняется явно — только при входе; на каждый запрос сотрудник читается из базы
            .securityContext {
                it.securityContextRepository(contextRepository).requireExplicitSave(true)
            }
            .authorizeHttpRequests {
                it.requestMatchers(*PUBLIC_PATHS.toTypedArray()).permitAll()
                    .requestMatchers("/api/auth/login").permitAll()
                    .anyRequest().authenticated()
            }
            // Клиент — JavaScript в браузере: токен лежит в cookie XSRF-TOKEN и возвращается заголовком X-XSRF-TOKEN
            .csrf {
                it.csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
                    .csrfTokenRequestHandler(CsrfTokenRequestAttributeHandler())
            }
            .formLogin { it.disable() }
            .httpBasic { it.disable() }
            .logout { it.disable() }
            .requestCache { it.disable() }
            .exceptionHandling {
                it.authenticationEntryPoint(RestAuthenticationEntryPoint())
                    .accessDeniedHandler(RestAccessDeniedHandler())
            }
            // После CsrfFilter: токен уже создан в запросе, остаётся заставить его «сработать»
            .addFilterAfter(CsrfCookieFilter(), CsrfFilter::class.java)
            .build()

    companion object {
        /**
         * Адреса, доступные без входа: страницы интерфейса, Swagger UI и описание API, проверка здоровья.
         * Страницы — только оболочки: данные они получают через REST, а он требует входа,
         * поэтому страница без сессии сама перенаправляет на страницу входа.
         */
        val PUBLIC_PATHS = listOf(
            "/", "/index.html", "/*.html", "/favicon.svg", "/css/**", "/js/**",
            "/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**",
            "/actuator/health",
        )
    }
}
