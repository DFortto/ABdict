// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.data.catalog

/**
 * Parser JSON (RFC 8259) minimalista em Kotlin puro, sem dependências externas nem reflexão.
 * Funciona de forma idêntica no Android runtime (incluindo builds com R8) e nos testes unitários JVM.
 */
internal object SimpleJsonParser {

    fun parse(json: String): Any? {
        val reader = JsonReader(json)
        val value = reader.readValue()
        reader.skipWhitespace()
        if (!reader.isAtEnd()) {
            throw IllegalArgumentException("Unexpected trailing JSON content at index ${reader.pos}")
        }
        return value
    }

    private class JsonReader(private val input: String) {
        var pos: Int = 0
            private set

        fun isAtEnd(): Boolean = pos >= input.length

        fun skipWhitespace() {
            while (pos < input.length && input[pos].isWhitespace()) {
                pos++
            }
        }

        fun readValue(): Any? {
            skipWhitespace()
            if (isAtEnd()) throw IllegalArgumentException("Unexpected end of JSON input")
            return when (val ch = input[pos]) {
                '{' -> readObject()
                '[' -> readArray()
                '"' -> readString()
                't' -> readLiteral("true", true)
                'f' -> readLiteral("false", false)
                'n' -> readLiteral("null", null)
                '-', in '0'..'9' -> readNumber()
                else -> throw IllegalArgumentException("Unexpected character '$ch' at index $pos")
            }
        }

        private fun readObject(): Map<String, Any?> {
            expect('{')
            skipWhitespace()
            val map = LinkedHashMap<String, Any?>()
            if (peek('}')) {
                pos++
                return map
            }
            while (true) {
                skipWhitespace()
                val key = readString()
                skipWhitespace()
                expect(':')
                val value = readValue()
                map[key] = value
                skipWhitespace()
                when {
                    peek(',') -> pos++
                    peek('}') -> {
                        pos++
                        return map
                    }
                    else -> throw IllegalArgumentException("Expected ',' or '}' at index $pos")
                }
            }
        }

        private fun readArray(): List<Any?> {
            expect('[')
            skipWhitespace()
            val list = ArrayList<Any?>()
            if (peek(']')) {
                pos++
                return list
            }
            while (true) {
                list.add(readValue())
                skipWhitespace()
                when {
                    peek(',') -> pos++
                    peek(']') -> {
                        pos++
                        return list
                    }
                    else -> throw IllegalArgumentException("Expected ',' or ']' at index $pos")
                }
            }
        }

        private fun readString(): String {
            expect('"')
            val sb = StringBuilder()
            while (pos < input.length) {
                val ch = input[pos++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= input.length) {
                            throw IllegalArgumentException("Unterminated escape sequence at end of JSON")
                        }
                        when (val esc = input[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > input.length) {
                                    throw IllegalArgumentException("Incomplete unicode escape at index $pos")
                                }
                                val hex = input.substring(pos, pos + 4)
                                val codePoint = hex.toIntOrNull(16)
                                    ?: throw IllegalArgumentException("Invalid unicode escape '\\u$hex'")
                                sb.append(codePoint.toChar())
                                pos += 4
                            }
                            else -> throw IllegalArgumentException("Invalid escape '\\$esc' at index ${pos - 1}")
                        }
                    }
                    else -> sb.append(ch)
                }
            }
            throw IllegalArgumentException("Unterminated JSON string")
        }

        private fun readNumber(): Number {
            val start = pos
            if (peek('-')) pos++
            while (pos < input.length && input[pos] in '0'..'9') pos++
            var isFloating = false
            if (peek('.')) {
                isFloating = true
                pos++
                while (pos < input.length && input[pos] in '0'..'9') pos++
            }
            if (peek('e') || peek('E')) {
                isFloating = true
                pos++
                if (peek('+') || peek('-')) pos++
                while (pos < input.length && input[pos] in '0'..'9') pos++
            }
            val token = input.substring(start, pos)
            return if (isFloating) {
                token.toDoubleOrNull()
                    ?: throw IllegalArgumentException("Invalid JSON number '$token'")
            } else {
                token.toLongOrNull()
                    ?: token.toDoubleOrNull()
                    ?: throw IllegalArgumentException("Invalid JSON number '$token'")
            }
        }

        private fun readLiteral(expected: String, result: Any?): Any? {
            if (!input.startsWith(expected, pos)) {
                throw IllegalArgumentException("Expected '$expected' at index $pos")
            }
            pos += expected.length
            return result
        }

        private fun expect(ch: Char) {
            if (isAtEnd() || input[pos] != ch) {
                throw IllegalArgumentException("Expected '$ch' at index $pos")
            }
            pos++
        }

        private fun peek(ch: Char): Boolean = pos < input.length && input[pos] == ch
    }
}
