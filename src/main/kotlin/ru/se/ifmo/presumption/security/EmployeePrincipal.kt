package ru.se.ifmo.presumption.security

import org.springframework.security.core.GrantedAuthority
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.core.userdetails.UserDetails

/**
 * Сотрудник в контексте безопасности: кто вошёл и с какими ролями.
 *
 * Роли хранятся кодами справочника (`INVESTIGATOR`, `JUDGE`, …), а Spring Security
 * получает их как полномочия `ROLE_<код>` — по ним работают `@PreAuthorize`.
 */
class EmployeePrincipal(
    val id: Long,
    val login: String,
    val roles: Set<String>,
    val fullName: String,
    private val passwordHash: String,
) : UserDetails {

    /** Полномочия вида `ROLE_JUDGE` для проверок `hasRole('JUDGE')`. */
    val authorities: List<GrantedAuthority> = roles.map { SimpleGrantedAuthority("ROLE_$it") }

    /** Полномочия вида `ROLE_<код>` для проверок Spring Security. */
    override fun getAuthorities(): MutableCollection<out GrantedAuthority> = authorities.toMutableList()

    /** Хеш пароля — только для сверки при входе. */
    override fun getPassword(): String = passwordHash

    /** Логин сотрудника. */
    override fun getUsername(): String = login
}
