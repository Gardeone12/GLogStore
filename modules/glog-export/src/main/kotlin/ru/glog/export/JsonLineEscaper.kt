package ru.glog.export

import ru.glog.json.JsonStringEscaper

internal object JsonLineEscaper {
    fun escape(value: String): String = JsonStringEscaper.escape(value)
}
