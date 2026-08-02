package ru.garde.logstore.json

sealed class JsonScalar {
    data class StringValue(val value: String) : JsonScalar()

    data class NumberValue(val value: Long) : JsonScalar()

    data class BooleanValue(val value: Boolean) : JsonScalar()

    object NullValue : JsonScalar()
}

object JsonStringEscaper {
    fun escape(value: String): String =
        buildString(value.length + 16) {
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

object FlatJsonObjectParser {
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
                        '\\' -> append(parseEscapedSequence())
                        else -> {
                            require(char.code >= 0x20) { "Unescaped control character in JSON string." }
                            when {
                                Character.isHighSurrogate(char) -> {
                                    val low = text.getOrNull(index)
                                    require(low != null && Character.isLowSurrogate(low)) {
                                        "High surrogate is not followed by a low surrogate."
                                    }
                                    append(char)
                                    append(low)
                                    index++
                                }
                                Character.isLowSurrogate(char) ->
                                    fail("Unexpected low surrogate.")
                                else -> append(char)
                            }
                        }
                    }
                }
                fail("Unterminated JSON string.")
            }
        }

        private fun parseEscapedSequence(): String {
            if (index >= text.length) {
                fail("Unterminated JSON escape.")
            }
            return when (val escaped = text[index++]) {
                '"' -> "\""
                '\\' -> "\\"
                '/' -> "/"
                'b' -> "\b"
                'f' -> "\u000C"
                'n' -> "\n"
                'r' -> "\r"
                't' -> "\t"
                'u' -> parseUnicodeEscape()
                else -> fail("Unsupported JSON escape: \\$escaped")
            }
        }

        private fun parseUnicodeEscape(): String {
            val first = parseUnicodeCodeUnit()
            if (Character.isLowSurrogate(first)) {
                fail("Unexpected low surrogate escape.")
            }
            if (!Character.isHighSurrogate(first)) {
                return first.toString()
            }
            if (index + 6 > text.length || text[index] != '\\' || text[index + 1] != 'u') {
                fail("High surrogate escape is not followed by a low surrogate escape.")
            }
            index += 2
            val second = parseUnicodeCodeUnit()
            if (!Character.isLowSurrogate(second)) {
                fail("Invalid unicode surrogate pair.")
            }
            return "$first$second"
        }

        private fun parseUnicodeCodeUnit(): Char {
            if (index + 4 > text.length) {
                fail("Incomplete unicode escape.")
            }
            val code =
                text.substring(index, index + 4).toIntOrNull(radix = 16)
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
            if (peek() == '0') {
                index++
                if (peek() in '0'..'9') {
                    fail("Leading zeroes are not allowed in JSON numbers.")
                }
            } else {
                while (peek() in '0'..'9') {
                    index += 1
                }
            }
            require(index > digitsStart) { "Invalid JSON number." }
            if (peek() == '.' || peek() == 'e' || peek() == 'E') {
                fail("Only integer JSON numbers are supported.")
            }
            return text.substring(start, index).toLongOrNull()
                ?: fail("JSON integer is outside the Long range.")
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

        private fun fail(message: String): Nothing = throw IllegalArgumentException("$message At position $index.")
    }
}
