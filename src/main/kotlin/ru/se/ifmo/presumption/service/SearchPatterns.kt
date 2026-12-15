package ru.se.ifmo.presumption.service

/**
 * Шаблон для SQL `LIKE`: текст в нижнем регистре внутри `%…%`.
 * Символы `%` и `_` в тексте экранированы обратной косой чертой — запрос с `escape '\'`
 * ищет их как обычные символы.
 */
fun likePattern(value: String): String =
    "%" + value.lowercase(java.util.Locale.ROOT).replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
