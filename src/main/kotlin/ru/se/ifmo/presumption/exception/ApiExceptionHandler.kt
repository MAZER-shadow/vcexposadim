package ru.se.ifmo.presumption.exception

import org.slf4j.LoggerFactory
import org.springframework.dao.DataAccessException
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.core.AuthenticationException
import org.springframework.web.HttpRequestMethodNotSupportedException
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException
import org.springframework.web.multipart.MaxUploadSizeExceededException
import org.springframework.web.multipart.support.MissingServletRequestPartException
import org.springframework.web.server.ResponseStatusException
import org.springframework.web.servlet.resource.NoResourceFoundException
import ru.se.ifmo.presumption.dbfn.DbErrorTranslator
import java.io.IOException
import java.time.Instant
import java.util.UUID

/** Тело ошибки, которое получает клиент (NFR-09): код, понятное сообщение и идентификатор. */
data class ApiErrorResponse(
    /** Код ошибки: NOT_FOUND, CONFLICT, FORBIDDEN, VALIDATION_FAILED и т.д. */
    val errorCode: String,

    /** Сообщение для пользователя — без паролей, SQL и трассировок. */
    val message: String,

    /** Ошибки по полям запроса, если есть. */
    val fieldErrors: Map<String, String>? = null,

    /** Идентификатор ошибки для поиска в журнале сервера. */
    val errorId: String? = null,

    /** Момент ошибки. */
    val timestamp: Instant = Instant.now(),
)

/**
 * Превращает исключения приложения в JSON-ответы (NFR-09).
 *
 * Пользователь получает понятное сообщение и идентификатор ошибки, а технические
 * сведения остаются в журнале сервера.
 */
@RestControllerAdvice
class ApiExceptionHandler(private val dbErrors: DbErrorTranslator) {

    private val log = LoggerFactory.getLogger(javaClass)

    /** Доменные исключения: у каждого свой код ответа. */
    @ExceptionHandler(ApiException::class)
    fun handleApi(e: ApiException): ResponseEntity<ApiErrorResponse> =
        response(statusOf(e), ApiErrorResponse(e.errorCode, e.message))

    /** Ошибка СУБД, дошедшая до контроллера: переводим в доменное исключение. */
    @ExceptionHandler(DataAccessException::class)
    fun handleDatabase(e: DataAccessException): ResponseEntity<ApiErrorResponse> =
        when (val translated = dbErrors.translate(e)) {
            is ApiException -> handleApi(translated)
            else -> unexpected(e)
        }

    /** Поле запроса не прошло проверку. */
    @ExceptionHandler(MethodArgumentNotValidException::class)
    fun handleValidation(e: MethodArgumentNotValidException): ResponseEntity<ApiErrorResponse> {
        val fields = e.bindingResult.fieldErrors.associate { f -> f.field to (f.defaultMessage ?: "Недопустимое значение") }
        return response(HttpStatus.BAD_REQUEST, ApiErrorResponse("VALIDATION_FAILED", "Запрос не прошёл проверку данных", fields))
    }

    /** Тело запроса не разобранось. */
    @ExceptionHandler(HttpMessageNotReadableException::class)
    fun handleUnreadable(e: HttpMessageNotReadableException): ResponseEntity<ApiErrorResponse> =
        response(HttpStatus.BAD_REQUEST, ApiErrorResponse("VALIDATION_FAILED", "Тело запроса не разобрано: проверьте формат JSON и дат"))

    /** В multipart-запросе нет обязательной части. */
    @ExceptionHandler(MissingServletRequestPartException::class)
    fun handleMissingPart(e: MissingServletRequestPartException): ResponseEntity<ApiErrorResponse> =
        response(HttpStatus.BAD_REQUEST, ApiErrorResponse("VALIDATION_FAILED", "В запросе нет части «${e.requestPartName}»"))

    /** Файл слишком большой. */
    @ExceptionHandler(MaxUploadSizeExceededException::class)
    fun handleTooLarge(e: MaxUploadSizeExceededException): ResponseEntity<ApiErrorResponse> =
        response(HttpStatus.PAYLOAD_TOO_LARGE, ApiErrorResponse("FILE_TOO_LARGE", "Файл слишком большой"))

    /** Нет роли на операцию, когда проверка сработала внутри веб-слоя. */
    @ExceptionHandler(AccessDeniedException::class)
    fun handleAccessDenied(e: AccessDeniedException): ResponseEntity<ApiErrorResponse> =
        response(HttpStatus.FORBIDDEN, ApiErrorResponse("FORBIDDEN", "Недостаточно полномочий для этой операции"))

    /** Неверный логин или пароль из механизма входа. */
    @ExceptionHandler(AuthenticationException::class)
    fun handleAuthentication(e: AuthenticationException): ResponseEntity<ApiErrorResponse> =
        response(HttpStatus.UNAUTHORIZED, ApiErrorResponse("UNAUTHENTICATED", "Неверный логин или пароль"))

    /** Ошибка с уже заданным статусом — например, «файл не найден». */
    @ExceptionHandler(ResponseStatusException::class)
    fun handleStatus(e: ResponseStatusException): ResponseEntity<ApiErrorResponse> =
        response(e.statusCode, ApiErrorResponse(e.statusCode.value().toString(), e.reason ?: "Запрос отклонён"))

    /** Метод HTTP не поддерживается адресом: например, POST там, где есть только GET. */
    @ExceptionHandler(HttpRequestMethodNotSupportedException::class)
    fun handleMethodNotSupported(e: HttpRequestMethodNotSupportedException): ResponseEntity<ApiErrorResponse> =
        response(HttpStatus.METHOD_NOT_ALLOWED, ApiErrorResponse("METHOD_NOT_ALLOWED", "Метод ${e.method} не поддерживается этим адресом"))

    /** Адреса нет ни среди страниц интерфейса, ни среди запросов API. */
    @ExceptionHandler(NoResourceFoundException::class)
    fun handleNoResource(e: NoResourceFoundException): ResponseEntity<ApiErrorResponse> =
        response(HttpStatus.NOT_FOUND, ApiErrorResponse("NOT_FOUND", "Адрес не найден"))

    /** Параметр адреса или строки запроса не читается как число или дата. */
    @ExceptionHandler(MethodArgumentTypeMismatchException::class)
    fun handleTypeMismatch(e: MethodArgumentTypeMismatchException): ResponseEntity<ApiErrorResponse> =
        response(HttpStatus.BAD_REQUEST, ApiErrorResponse("VALIDATION_FAILED", "Параметр «${e.name}» имеет неверный формат"))

    /**
     * Клиент разорвал соединение, не дождавшись ответа: закрыл вкладку с SSE-потоком
     * или отменил загрузку. Это не ошибка сервера, поэтому в журнал пишется отладочная запись.
     */
    @ExceptionHandler(IOException::class)
    fun handleClientAbort(e: IOException): ResponseEntity<ApiErrorResponse>? {
        val aborted = e.javaClass.simpleName == "ClientAbortException" ||
            e.message?.contains("Broken pipe") == true || e.message?.contains("Connection reset") == true
        if (aborted) {
            log.debug("Клиент разорвал соединение: {}", e.message)
            return null
        }
        return unexpected(e)
    }

    /** Всё остальное: клиент получает идентификатор, подробности — в журнал. */
    @ExceptionHandler(Exception::class)
    fun handleUnexpected(e: Exception): ResponseEntity<ApiErrorResponse> = unexpected(e)

    private fun unexpected(e: Exception): ResponseEntity<ApiErrorResponse> {
        val errorId = UUID.randomUUID().toString()
        log.error("Внутренняя ошибка [{}]: {}", errorId, e.message, e)
        return response(
            HttpStatus.INTERNAL_SERVER_ERROR,
            ApiErrorResponse("INTERNAL_ERROR", "Внутренняя ошибка сервера. Идентификатор: $errorId", errorId = errorId),
        )
    }

    private fun response(status: HttpStatusCode, body: ApiErrorResponse): ResponseEntity<ApiErrorResponse> =
        ResponseEntity.status(status).contentType(org.springframework.http.MediaType.APPLICATION_JSON).body(body)

    private fun statusOf(e: ApiException): HttpStatus = when (e) {
        is NotFoundException -> HttpStatus.NOT_FOUND
        is ForbiddenException -> HttpStatus.FORBIDDEN
        is ConflictException -> HttpStatus.CONFLICT
        is BusinessRuleException -> HttpStatus.UNPROCESSABLE_ENTITY
        is ValidationException -> HttpStatus.BAD_REQUEST
        is UnauthenticatedException -> HttpStatus.UNAUTHORIZED
        is ServiceUnavailableException -> HttpStatus.SERVICE_UNAVAILABLE
        else -> HttpStatus.BAD_REQUEST
    }
}
