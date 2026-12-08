package ru.se.ifmo.presumption.dto

import io.swagger.v3.oas.annotations.media.Schema
import org.springframework.data.domain.Page

/** Страница списка: содержимое и сведения о разбиении. */
data class PageResponse<T : Any>(
    @field:Schema(description = "Элементы страницы") val content: List<T>,
    @field:Schema(description = "Номер страницы, начиная с 0") val page: Int,
    @field:Schema(description = "Размер страницы") val size: Int,
    @field:Schema(description = "Всего элементов") val totalElements: Long,
    @field:Schema(description = "Всего страниц") val totalPages: Int,
)

/** Превращает страницу Spring Data в ответ API, преобразуя каждый элемент. */
fun <E : Any, V : Any> Page<E>.toResponse(mapper: (E) -> V): PageResponse<V> =
    PageResponse(content.map(mapper), number, size, totalElements, totalPages)

/** Параметры разбиения: страница и размер с разумными границами. */
data class PageRequest(
    @field:Schema(description = "Номер страницы, начиная с 0", defaultValue = "0") val page: Int = 0,
    @field:Schema(description = "Размер страницы, 1…100", defaultValue = "20") val size: Int = 20,
) {
    /** Границы страницы с защитой от отрицательного номера и слишком большого размера. */
    fun toPageable(): org.springframework.data.domain.PageRequest {
        val safePage = page.coerceAtLeast(0)
        val safeSize = size.coerceIn(1, 100)
        return org.springframework.data.domain.PageRequest.of(safePage, safeSize)
    }
}

/** Пара «код — название» для элементов справочников. */
data class CodeNameView(
    @field:Schema(description = "Код, который используется в запросах", example = "JUDGE") val code: String,
    @field:Schema(description = "Название по-русски", example = "Судья") val name: String,
)

/** Элемент справочника с идентификатором строки: по нему интерфейс узнаёт название ссылки в записи журнала действий. */
data class DictionaryItemView(
    @field:Schema(description = "Идентификатор строки справочника", example = "2") val id: Long,
    @field:Schema(description = "Код, который используется в запросах", example = "JUDGE") val code: String,
    @field:Schema(description = "Название по-русски", example = "Судья") val name: String,
)

/** Запись справочника с идентификатором (подразделение, зал). */
data class ItemView(
    val id: Long,
    val name: String,
)
