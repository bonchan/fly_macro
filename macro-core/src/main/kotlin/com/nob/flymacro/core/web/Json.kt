package com.nob.flymacro.core.web

/** Maps, lists, texts, numbers and booleans as JSON. */
internal fun json(value: Any?): String = when (value) {
    is Map<*, *> -> value.entries.joinToString(",", "{", "}") { (key, inside) -> "${json(key)}:${json(inside)}" }
    is List<*> -> value.joinToString(",", "[", "]") { json(it) }
    is String -> buildString {
        append('"')
        for (letter in value) {
            when {
                letter == '"' || letter == '\\' -> append('\\').append(letter)
                letter < ' ' -> append("\\u00").append(letter.code.toString(16).padStart(2, '0'))
                else -> append(letter)
            }
        }
        append('"')
    }
    else -> value.toString()
}
