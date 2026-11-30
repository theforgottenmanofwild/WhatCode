package com.whatcode.lsp

/**
 * A small JSON reader and writer for the language server messages. Objects come out as [Map]s, arrays as [List]s, whole
 * numbers as [Long], other numbers as [Double]; strings, booleans and null are themselves. No Android here, so it
 * can be tested on the computer.
 */
object Json {

    class ParseException(message: String) : Exception(message)

    private const val MAX_DEPTH = 64

    fun parse(text: String): Any? {
        val p = Parser(text)
        p.skip()
        val v = p.value(0)
        p.skip()
        if (p.pos != text.length) throw ParseException("Extra text after the value at ${p.pos}")
        return v
    }

    fun write(value: Any?): String = StringBuilder().also { write(it, value) }.toString()

    private fun write(out: StringBuilder, v: Any?) {
        when (v) {
            null -> out.append("null")
            is Boolean -> out.append(v)
            is Int, is Long -> out.append(v.toString())
            is Number -> out.append(if (v.toDouble().isFinite()) v.toString() else "null")
            is String -> quote(out, v)
            is Map<*, *> -> {
                out.append('{')
                var first = true
                for ((k, x) in v) {
                    if (!first) out.append(',')
                    first = false
                    quote(out, k.toString())
                    out.append(':')
                    write(out, x)
                }
                out.append('}')
            }
            is Iterable<*> -> {
                out.append('[')
                var first = true
                for (x in v) {
                    if (!first) out.append(',')
                    first = false
                    write(out, x)
                }
                out.append(']')
            }
            else -> quote(out, v.toString())
        }
    }

    private fun quote(out: StringBuilder, s: String) {
        out.append('"')
        for (c in s) {
            when {
                c == '"' -> out.append("\\\"")
                c == '\\' -> out.append("\\\\")
                c == '\n' -> out.append("\\n")
                c == '\r' -> out.append("\\r")
                c == '\t' -> out.append("\\t")
                c < ' ' -> out.append("\\u").append(String.format("%04x", c.code))
                else -> out.append(c)
            }
        }
        out.append('"')
    }

    private class Parser(val s: String) {
        var pos = 0

        fun skip() {
            while (pos < s.length && (s[pos] == ' ' || s[pos] == '\n' || s[pos] == '\r' || s[pos] == '\t')) pos++
        }

        fun value(depth: Int): Any? {
            if (depth > MAX_DEPTH) throw ParseException("Nested too deep")
            if (pos >= s.length) throw ParseException("Unexpected end")
            return when (val c = s[pos]) {
                '{' -> obj(depth)
                '[' -> arr(depth)
                '"' -> str()
                't' -> word("true", true)
                'f' -> word("false", false)
                'n' -> word("null", null)
                else -> if (c == '-' || c in '0'..'9') num() else throw ParseException("Unexpected '$c' at $pos")
            }
        }

        private fun word(w: String, v: Any?): Any? {
            if (!s.startsWith(w, pos)) throw ParseException("Unexpected text at $pos")
            pos += w.length
            return v
        }

        private fun obj(depth: Int): Map<String, Any?> {
            val m = LinkedHashMap<String, Any?>()
            pos++
            skip()
            if (pos < s.length && s[pos] == '}') {
                pos++
                return m
            }
            while (true) {
                skip()
                if (pos >= s.length || s[pos] != '"') throw ParseException("Expected a name at $pos")
                val k = str()
                skip()
                if (pos >= s.length || s[pos] != ':') throw ParseException("Expected ':' at $pos")
                pos++
                skip()
                m[k] = value(depth + 1)
                skip()
                if (pos >= s.length) throw ParseException("Unexpected end")
                if (s[pos] == ',') {
                    pos++
                    continue
                }
                if (s[pos] == '}') {
                    pos++
                    return m
                }
                throw ParseException("Expected ',' or '}' at $pos")
            }
        }

        private fun arr(depth: Int): List<Any?> {
            val l = ArrayList<Any?>()
            pos++
            skip()
            if (pos < s.length && s[pos] == ']') {
                pos++
                return l
            }
            while (true) {
                skip()
                l.add(value(depth + 1))
                skip()
                if (pos >= s.length) throw ParseException("Unexpected end")
                if (s[pos] == ',') {
                    pos++
                    continue
                }
                if (s[pos] == ']') {
                    pos++
                    return l
                }
                throw ParseException("Expected ',' or ']' at $pos")
            }
        }

        private fun str(): String {
            val b = StringBuilder()
            pos++
            while (true) {
                if (pos >= s.length) throw ParseException("Unfinished string")
                val c = s[pos++]
                when (c) {
                    '"' -> return b.toString()
                    '\\' -> {
                        if (pos >= s.length) throw ParseException("Unfinished string")
                        when (val e = s[pos++]) {
                            '"' -> b.append('"')
                            '\\' -> b.append('\\')
                            '/' -> b.append('/')
                            'b' -> b.append('\b')
                            'f' -> b.append('\u000C')
                            'n' -> b.append('\n')
                            'r' -> b.append('\r')
                            't' -> b.append('\t')
                            'u' -> {
                                if (pos + 4 > s.length) throw ParseException("Bad \\u escape")
                                b.append(s.substring(pos, pos + 4).toIntOrNull(16)?.toChar() ?: throw ParseException("Bad \\u escape"))
                                pos += 4
                            }
                            else -> throw ParseException("Bad escape \\$e")
                        }
                    }
                    else -> b.append(c)
                }
            }
        }

        private fun num(): Any {
            val start = pos
            if (s[pos] == '-') pos++
            while (pos < s.length && (s[pos] in '0'..'9' || s[pos] == '.' || s[pos] == 'e' || s[pos] == 'E' || s[pos] == '+' || s[pos] == '-')) pos++
            val t = s.substring(start, pos)
            return t.toLongOrNull() ?: t.toDoubleOrNull() ?: throw ParseException("Bad number '$t'")
        }
    }
}
