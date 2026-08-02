package ru.garde.logstore.export

import ru.garde.logstore.json.JsonStringEscaper

internal object JsonLineEscaper {
    fun escape(value: String): String = JsonStringEscaper.escape(value)
}
