package ru.garde.logstore.export

import ru.garde.logstore.core.LogRecord

internal object TextLogFormatter {
    fun format(
        record: LogRecord,
        options: LogExportOptions,
    ): String {
        val payload =
            if (options.includePayloadText) {
                record.payloadAsString(options.charset).oneLine()
            } else {
                "<payload: ${record.payload.size} bytes>"
            }

        return "[id=${record.id} timestampMillis=${record.timestampMillis} type=${record.type} " +
            "flags=${record.flags} size=${record.payload.size}] $payload"
    }

    private fun String.oneLine(): String =
        buildString(length) {
            this@oneLine.forEach { char ->
                when (char) {
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> {
                        if (char.code < 0x20) {
                            append(' ')
                        } else {
                            append(char)
                        }
                    }
                }
            }
        }
}
