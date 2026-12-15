package ru.se.ifmo.presumption.exception

/**
 * Доменное исключение: у него есть код для клиента и понятное сообщение (NFR-09).
 * Сообщения не содержат паролей, SQL и трассировок; технические сведения остаются на сервере.
 */
abstract class ApiException(
    /** Код ошибки, который клиент получает в JSON. */
    val errorCode: String,
    override val message: String,
) : RuntimeException(message)

/** Объект не найден. */
class NotFoundException(message: String) : ApiException("NOT_FOUND", message)

/** Нет роли или права на объект (NFR-03). */
class ForbiddenException(message: String) : ApiException("FORBIDDEN", message)

/** Конфликт состояния: запись уже существует или параллельный запрос успел изменить объект раньше (NFR-06). */
class ConflictException(message: String) : ApiException("CONFLICT", message)

/** Нарушено правило предметной области, в том числе пришедшее из СУБД. */
class BusinessRuleException(message: String) : ApiException("BUSINESS_RULE_VIOLATION", message)

/** Запрос без входа в систему. */
class UnauthenticatedException(message: String = "Требуется вход в систему") : ApiException("UNAUTHENTICATED", message)

/** Запрос не прошёл проверку данных. */
class ValidationException(message: String) : ApiException("VALIDATION_FAILED", message)

/** База данных недоступна: запрос отклонён временно, его нужно повторить позже. */
class ServiceUnavailableException(
    message: String = "Сервис временно недоступен: нет связи с базой данных. Повторите через минуту",
) : ApiException("SERVICE_UNAVAILABLE", message)
