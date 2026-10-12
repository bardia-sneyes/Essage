package com.essage.core.agents.net

/**
 * A small JSON reader and writer for the agent protocols. Values map to Kotlin as: object ->
 * [Map]<String, Any?>, array -> [List]<Any?>, string -> [String], number -> [Long] when it is a
 * whole number that fits, else [Double], true/false -> [Boolean], null -> null.
 *
 * Written by hand so the same code runs in JVM unit tests and on the phone (Android's org.json
 * is only a stub off-device) without pulling in a serialization library.
 */
object Json {

    class SyntaxError(message: String) : Exception(message)

    fun parse(text: String): Any? {
        val reader = Reader(text)
        reader.skipSpace()
        val value = reader.value()
        reader.skipSpace()
        if (!reader.atEnd()) throw SyntaxError("Unexpected text at ${reader.pos}")
        return value
    }

    /** [parse] that expects an object; null for anything else, or for text that isn't JSON. */
    fun parseObject(text: String): Map<String, Any?>? = try {
        @Suppress("UNCHECKED_CAST")
        parse(text) as? Map<String, Any?>
    } catch (e: SyntaxError) {
        null
    }

    fun write(value: Any?): String = StringBuilder().also { write(value, it) }.toString()

    private fun write(value: Any?, out: StringBuilder) {
        when (value) {
            null -> out.append("null")
            is String -> quote(value, out)
            is Boolean -> out.append(value)
            is Int, is Long, is Short, is Byte -> out.append(value)
            is Double -> out.append(if (value.isFinite()) value.toString() else "null")
            is Float -> out.append(if (value.isFinite()) value.toString() else "null")
            is Map<*, *> -> {
                out.append('{')
                var first = true
                for ((k, v) in value) {
                    if (!first) out.append(',')
                    first = false
                    quote(k.toString(), out)
                    out.append(':')
                    write(v, out)
                }
                out.append('}')
            }
            is Iterable<*> -> {
                out.append('[')
                var first = true
                for (v in value) {
                    if (!first) out.append(',')
                    first = false
                    write(v, out)
                }
                out.append(']')
            }
            else -> quote(value.toString(), out)
        }
    }

    private fun quote(text: String, out: StringBuilder) {
        out.append('"')
        for (c in text) {
            when (c) {
                '"' -> out.append("\\\"")
                '\\' -> out.append("\\\\")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                '\b' -> out.append("\\b")
                '\u000C' -> out.append("\\f")
                else -> if (c < ' ' || c == ' ' || c == ' ') {
                    out.append("\\u").append(String.format("%04x", c.code))
                } else {
                    out.append(c)
                }
            }
        }
        out.append('"')
    }

    private class Reader(val text: String) {
        var pos = 0

        fun atEnd() = pos >= text.length

        fun skipSpace() {
            while (pos < text.length && text[pos].let { it == ' ' || it == '\n' || it == '\r' || it == '\t' }) pos++
        }

        fun value(): Any? {
            if (atEnd()) throw SyntaxError("Unexpected end")
            return when (val c = text[pos]) {
                '{' -> obj()
                '[' -> array()
                '"' -> string()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> if (c == '-' || c in '0'..'9') number() else throw SyntaxError("Unexpected '$c' at $pos")
            }
        }

        private fun literal(word: String, result: Any?): Any? {
            if (!text.startsWith(word, pos)) throw SyntaxError("Bad literal at $pos")
            pos += word.length
            return result
        }

        private fun obj(): Map<String, Any?> {
            pos++ // {
            val map = LinkedHashMap<String, Any?>()
            skipSpace()
            if (peek() == '}') {
                pos++
                return map
            }
            while (true) {
                skipSpace()
                if (peek() != '"') throw SyntaxError("Expected a key at $pos")
                val key = string()
                skipSpace()
                expect(':')
                skipSpace()
                map[key] = value()
                skipSpace()
                when (peek()) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return map
                    }
                    else -> throw SyntaxError("Expected , or } at $pos")
                }
            }
        }

        private fun array(): List<Any?> {
            pos++ // [
            val list = ArrayList<Any?>()
            skipSpace()
            if (peek() == ']') {
                pos++
                return list
            }
            while (true) {
                skipSpace()
                list += value()
                skipSpace()
                when (peek()) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return list
                    }
                    else -> throw SyntaxError("Expected , or ] at $pos")
                }
            }
        }

        private fun string(): String {
            pos++ // opening quote
            val out = StringBuilder()
            while (true) {
                if (atEnd()) throw SyntaxError("Unterminated string")
                val c = text[pos++]
                when (c) {
                    '"' -> return out.toString()
                    '\\' -> {
                        if (atEnd()) throw SyntaxError("Unterminated escape")
                        when (val e = text[pos++]) {
                            '"' -> out.append('"')
                            '\\' -> out.append('\\')
                            '/' -> out.append('/')
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000C')
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'u' -> {
                                if (pos + 4 > text.length) throw SyntaxError("Bad unicode escape")
                                val hex = text.substring(pos, pos + 4)
                                out.append(hex.toIntOrNull(16)?.toChar() ?: throw SyntaxError("Bad unicode escape"))
                                pos += 4
                            }
                            else -> throw SyntaxError("Bad escape \\$e")
                        }
                    }
                    else -> out.append(c)
                }
            }
        }

        private fun number(): Any {
            val start = pos
            if (peek() == '-') pos++
            while (!atEnd() && text[pos].let { it in '0'..'9' || it == '.' || it == 'e' || it == 'E' || it == '+' || it == '-' }) pos++
            val raw = text.substring(start, pos)
            if (raw.none { it == '.' || it == 'e' || it == 'E' }) raw.toLongOrNull()?.let { return it }
            return raw.toDoubleOrNull() ?: throw SyntaxError("Bad number '$raw'")
        }

        private fun peek(): Char = if (atEnd()) throw SyntaxError("Unexpected end") else text[pos]

        private fun expect(c: Char) {
            if (peek() != c) throw SyntaxError("Expected '$c' at $pos")
            pos++
        }
    }
}

/** Typed reads off a parsed JSON object. */
internal fun Map<String, Any?>.str(key: String): String? = this[key] as? String
internal fun Map<String, Any?>.long(key: String): Long? = (this[key] as? Number)?.toLong()

@Suppress("UNCHECKED_CAST")
internal fun Map<String, Any?>.obj(key: String): Map<String, Any?>? = this[key] as? Map<String, Any?>

@Suppress("UNCHECKED_CAST")
internal fun Map<String, Any?>.list(key: String): List<Any?>? = this[key] as? List<Any?>
