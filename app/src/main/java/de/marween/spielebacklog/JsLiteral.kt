package de.marween.spielebacklog

/**
 * Liest JavaScript-Objekt-Literale (wie im QuestPorts-Katalog):
 * Schlüssel ohne Anführungszeichen, '…', "…" und `…`, Kommentare, Komma am Ende.
 */
class JsLiteral(private val s: String, private var i: Int = 0) {

    fun value(): Any? {
        ws()
        if (i >= s.length) return null
        return when (s[i]) {
            '{' -> obj()
            '[' -> arr()
            '\'', '"', '`' -> str()
            else -> token()
        }
    }

    private fun obj(): Map<String, Any?> {
        val m = LinkedHashMap<String, Any?>()
        i++ // {
        while (true) {
            ws()
            if (i >= s.length) return m
            if (s[i] == '}') { i++; return m }
            if (s[i] == ',') { i++; continue }
            val key = if (s[i] == '\'' || s[i] == '"' || s[i] == '`') str() else ident()
            ws()
            if (i < s.length && s[i] == ':') {
                i++
                m[key] = value()
            } else {
                m[key] = null // Kurzschreibweise { foo }
            }
        }
    }

    private fun arr(): List<Any?> {
        val l = ArrayList<Any?>()
        i++ // [
        while (true) {
            ws()
            if (i >= s.length) return l
            when (s[i]) {
                ']' -> { i++; return l }
                ',' -> i++
                else -> l += value()
            }
        }
    }

    private fun str(): String {
        val q = s[i++]
        val b = StringBuilder()
        while (i < s.length) {
            val c = s[i++]
            if (c == q) break
            if (c == '\\' && i < s.length) {
                when (val e = s[i++]) {
                    'n' -> b.append('\n'); 't' -> b.append('\t'); 'r' -> {}
                    'u' -> {
                        val hex = s.substring(i, minOf(i + 4, s.length))
                        hex.toIntOrNull(16)?.let { b.append(it.toChar()); i += 4 } ?: b.append('u')
                    }
                    '\n' -> {}
                    else -> b.append(e)
                }
            } else b.append(c)
        }
        return b.toString()
    }

    private fun ident(): String {
        val st = i
        while (i < s.length && (s[i].isLetterOrDigit() || s[i] == '_' || s[i] == '$')) i++
        if (st == i) i++ // unbekanntes Zeichen überspringen
        return s.substring(st, i)
    }

    private fun token(): Any? {
        val st = i
        while (i < s.length && s[i] !in ",}]\n") i++
        val t = s.substring(st, i).trim()
        return when (t) {
            "true" -> true
            "false" -> false
            "null", "undefined" -> null
            else -> t.toDoubleOrNull() ?: t
        }
    }

    private fun ws() {
        while (i < s.length) {
            val c = s[i]
            if (c.isWhitespace()) { i++; continue }
            if (c == '/' && i + 1 < s.length && s[i + 1] == '/') {
                while (i < s.length && s[i] != '\n') i++; continue
            }
            if (c == '/' && i + 1 < s.length && s[i + 1] == '*') {
                val end = s.indexOf("*/", i + 2)
                i = if (end < 0) s.length else end + 2; continue
            }
            break
        }
    }

    companion object {
        /** Sucht `name … = [` und liest das Array dahinter. */
        fun arrayAfter(src: String, name: String): List<Any?> {
            val at = src.indexOf(name)
            if (at < 0) return emptyList()
            val eq = src.indexOf('=', at)
            val br = src.indexOf('[', if (eq < 0) at else eq)
            if (br < 0) return emptyList()
            @Suppress("UNCHECKED_CAST")
            return JsLiteral(src, br).value() as? List<Any?> ?: emptyList()
        }
    }
}
