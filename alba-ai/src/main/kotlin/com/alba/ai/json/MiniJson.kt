package com.alba.ai.json

/**
 * A minimal, dependency-free JSON reader/writer — just enough
 * for the provider APIs ALBA speaks to. Pure Kotlin so the exact
 * code that builds and parses provider payloads is unit-testable
 * on any host.
 *
 * Parsed values use plain types: Map<String, Any?> for objects,
 * List<Any?> for arrays, String, Double, Boolean and null.
 */
object MiniJson {

    /** Parses [text] into plain Kotlin values. Throws on malformed input. */
    fun parse(text: String): Any? {
        val parser = Parser(text)
        val value = parser.readValue()
        parser.skipWhitespace()
        if (!parser.atEnd()) throw IllegalArgumentException("trailing characters in JSON")
        return value
    }

    /** Serializes plain Kotlin values (Map/List/String/Number/Boolean/null). */
    fun stringify(value: Any?): String {
        val out = StringBuilder()
        writeValue(out, value)
        return out.toString()
    }

    private fun writeValue(out: StringBuilder, value: Any?) {
        when (value) {
            null -> out.append("null")
            is String -> writeString(out, value)
            is Boolean -> out.append(if (value) "true" else "false")
            is Number -> out.append(value.toString())
            is Map<*, *> -> {
                out.append('{')
                var first = true
                for ((k, v) in value) {
                    if (!first) out.append(',')
                    first = false
                    writeString(out, k.toString())
                    out.append(':')
                    writeValue(out, v)
                }
                out.append('}')
            }
            is List<*> -> {
                out.append('[')
                value.forEachIndexed { i, v ->
                    if (i > 0) out.append(',')
                    writeValue(out, v)
                }
                out.append(']')
            }
            else -> throw IllegalArgumentException("cannot serialize ${value::class}")
        }
    }

    private fun writeString(out: StringBuilder, value: String) {
        out.append('"')
        for (c in value) {
            when (c) {
                '"' -> out.append("\\\"")
                '\\' -> out.append("\\\\")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                else -> if (c < ' ') {
                    out.append("\\u").append(c.code.toString(16).padStart(4, '0'))
                } else {
                    out.append(c)
                }
            }
        }
        out.append('"')
    }

    private class Parser(private val text: String) {
        private var pos = 0

        fun atEnd(): Boolean = pos >= text.length

        fun skipWhitespace() {
            while (pos < text.length && text[pos].isWhitespace()) pos++
        }

        fun readValue(): Any? {
            skipWhitespace()
            if (atEnd()) throw IllegalArgumentException("unexpected end of JSON")
            return when (text[pos]) {
                '{' -> readObject()
                '[' -> readArray()
                '"' -> readString()
                't', 'f' -> readBoolean()
                'n' -> readNull()
                else -> readNumber()
            }
        }

        private fun readObject(): Map<String, Any?> {
            expect('{')
            val map = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (peek() == '}') {
                pos++
                return map
            }
            while (true) {
                skipWhitespace()
                val key = readString()
                skipWhitespace()
                expect(':')
                map[key] = readValue()
                skipWhitespace()
                when (next()) {
                    '}' -> return map
                    ',' -> continue
                    else -> throw IllegalArgumentException("expected ',' or '}' in object")
                }
            }
        }

        private fun readArray(): List<Any?> {
            expect('[')
            val list = mutableListOf<Any?>()
            skipWhitespace()
            if (peek() == ']') {
                pos++
                return list
            }
            while (true) {
                list += readValue()
                skipWhitespace()
                when (next()) {
                    ']' -> return list
                    ',' -> continue
                    else -> throw IllegalArgumentException("expected ',' or ']' in array")
                }
            }
        }

        private fun readString(): String {
            expect('"')
            val out = StringBuilder()
            while (true) {
                if (atEnd()) throw IllegalArgumentException("unterminated string")
                val c = text[pos++]
                when (c) {
                    '"' -> return out.toString()
                    '\\' -> {
                        if (atEnd()) throw IllegalArgumentException("unterminated escape")
                        when (val e = text[pos++]) {
                            '"' -> out.append('"')
                            '\\' -> out.append('\\')
                            '/' -> out.append('/')
                            'b' -> out.append('\b')
                            'f' -> out.append('')
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'u' -> {
                                if (pos + 4 > text.length) {
                                    throw IllegalArgumentException("bad unicode escape")
                                }
                                out.append(text.substring(pos, pos + 4).toInt(16).toChar())
                                pos += 4
                            }
                            else -> throw IllegalArgumentException("bad escape '\\$e'")
                        }
                    }
                    else -> out.append(c)
                }
            }
        }

        private fun readBoolean(): Boolean {
            return if (text.startsWith("true", pos)) {
                pos += 4
                true
            } else if (text.startsWith("false", pos)) {
                pos += 5
                false
            } else {
                throw IllegalArgumentException("bad literal at $pos")
            }
        }

        private fun readNull(): Any? {
            if (!text.startsWith("null", pos)) throw IllegalArgumentException("bad literal at $pos")
            pos += 4
            return null
        }

        private fun readNumber(): Double {
            val start = pos
            while (pos < text.length && text[pos] in "-+0123456789.eE") pos++
            if (start == pos) throw IllegalArgumentException("bad value at $pos")
            return text.substring(start, pos).toDouble()
        }

        private fun peek(): Char {
            if (atEnd()) throw IllegalArgumentException("unexpected end of JSON")
            return text[pos]
        }

        private fun next(): Char {
            if (atEnd()) throw IllegalArgumentException("unexpected end of JSON")
            return text[pos++]
        }

        private fun expect(c: Char) {
            skipWhitespace()
            if (atEnd() || text[pos] != c) throw IllegalArgumentException("expected '$c' at $pos")
            pos++
        }
    }
}
