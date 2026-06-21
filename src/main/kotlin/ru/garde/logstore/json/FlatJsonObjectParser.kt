package ru.garde.logstore.json

internal sealed class JsonScalar {
    data class StringValue(val value: String) : JsonScalar()
    data class NumberValue(val value: Long) : JsonScalar()
    data class BooleanValue(val value: Boolean) : JsonScalar()
    object NullValue : JsonScalar()
}

internal object JsonStringEscaper {
    fun escape(value: String): String = buildString(value.length + 16) {
        value.forEach { char ->
            when (char) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> {
                    if (char.code < 0x20) {
                        append("\\u")
                        append(char.code.toString(16).padStart(4, '0'))
                    } else {
                        append(char)
                    }
                }
            }
        }
    }
}

internal object FlatJsonObjectParser {
    fun parse(text: String): Map<String, JsonScalar> = Parser(text).parse()

    private class Parser(private val text: String) {
        private var index = 0

        fun parse(): Map<String, JsonScalar> {
            skipWhitespace()
            expect('{')
            skipWhitespace()

            val values = LinkedHashMap<String, JsonScalar>()
            if (consume('}')) {
                finish()
                return values
            }

            while (true) {
                skipWhitespace()
                val key = parseString()
                require(key !in values) { "Duplicate JSON key: $key" }
                skipWhitespace()
                expect(':')
                skipWhitespace()
                values[key] = parseValue()
                skipWhitespace()

                when {
                    consume(',') -> Unit
                    consume('}') -> {
                        finish()
                        return values
                    }
                    else -> fail("Expected ',' or '}'.")
                }
            }
        }

        private fun parseValue(): JsonScalar =
            when (peek()) {
                '"' -> JsonScalar.StringValue(parseString())
                '-', in '0'..'9' -> JsonScalar.NumberValue(parseNumber())
                't' -> {
                    expectLiteral("true")
                    JsonScalar.BooleanValue(true)
                }
                'f' -> {
                    expectLiteral("false")
                    JsonScalar.BooleanValue(false)
                }
                'n' -> {
                    expectLiteral("null")
                    JsonScalar.NullValue
                }
                '{', '[' -> fail("Nested JSON structures are not supported.")
                else -> fail("Unsupported JSON value.")
            }

        private fun parseString(): String {
            expect('"')
            return buildString {
                while (index < text.length) {
                    val char = text[index++]
                    when (char) {
                        '"' -> return@buildString
                        '\\' -> append(parseEscapedChar())
                        else -> {
                            require(char.code >= 0x20) { "Unescaped control character in JSON string." }
                            append(char)
                        }
                    }
                }
                fail("Unterminated JSON string.")
            }
        }

        private fun parseEscapedChar(): Char {
            if (index >= text.length) {
                fail("Unterminated JSON escape.")
            }
            return when (val escaped = text[index++]) {
                '"' -> '"'
                '\\' -> '\\'
                '/' -> '/'
                'b' -> '\b'
                'f' -> '\u000C'
                'n' -> '\n'
                'r' -> '\r'
                't' -> '\t'
                'u' -> parseUnicodeEscape()
                else -> fail("Unsupported JSON escape: \\$escaped")
            }
        }

        private fun parseUnicodeEscape(): Char {
            if (index + 4 > text.length) {
                fail("Incomplete unicode escape.")
            }
            val code = text.substring(index, index + 4).toIntOrNull(radix = 16)
                ?: fail("Invalid unicode escape.")
            index += 4
            return code.toChar()
        }

        private fun parseNumber(): Long {
            val start = index
            if (peek() == '-') {
                index += 1
            }
            val digitsStart = index
            while (peek() in '0'..'9') {
                index += 1
            }
            require(index > digitsStart) { "Invalid JSON number." }
            if (peek() == '.' || peek() == 'e' || peek() == 'E') {
                fail("Only integer JSON numbers are supported.")
            }
            return text.substring(start, index).toLong()
        }

        private fun expectLiteral(literal: String) {
            if (!text.startsWith(literal, index)) {
                fail("Expected $literal.")
            }
            index += literal.length
        }

        private fun finish() {
            skipWhitespace()
            if (index != text.length) {
                fail("Unexpected trailing characters.")
            }
        }

        private fun skipWhitespace() {
            while (peek() == ' ' || peek() == '\n' || peek() == '\r' || peek() == '\t') {
                index += 1
            }
        }

        private fun expect(char: Char) {
            if (!consume(char)) {
                fail("Expected '$char'.")
            }
        }

        private fun consume(char: Char): Boolean {
            if (peek() != char) {
                return false
            }
            index += 1
            return true
        }

        private fun peek(): Char? = text.getOrNull(index)

        private fun fail(message: String): Nothing =
            throw IllegalArgumentException("$message At position $index.")
    }
}