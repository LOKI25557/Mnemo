package com.mnemo.core.database.entity

/**
 * Dependency-free JSON map serializer/deserializer for `Map<String, String>`.
 * Works identically on Android runtime and host JVM unit tests without org.json stubs.
 */
object MetadataJsonSerializer {

    fun encode(map: Map<String, String>): String {
        if (map.isEmpty()) return "{}"
        val sb = StringBuilder("{")
        var first = true
        for ((k, v) in map) {
            if (!first) sb.append(',')
            first = false
            sb.append('"').append(escape(k)).append("\":\"").append(escape(v)).append('"')
        }
        sb.append('}')
        return sb.toString()
    }

    fun decode(json: String?): Map<String, String> {
        val raw = json?.trim() ?: return emptyMap()
        if (raw.length < 2 || raw.first() != '{' || raw.last() != '}') return emptyMap()
        val body = raw.substring(1, raw.length - 1).trim()
        if (body.isEmpty()) return emptyMap()

        val result = linkedMapOf<String, String>()
        var i = 0
        while (i < body.length) {
            while (i < body.length && (body[i].isWhitespace() || body[i] == ',')) i++
            if (i >= body.length) break
            val keyPair = readQuotedString(body, i) ?: break
            val key = keyPair.first
            i = keyPair.second
            while (i < body.length && (body[i].isWhitespace() || body[i] == ':')) i++
            if (i >= body.length) break
            val valPair = readQuotedString(body, i) ?: break
            result[key] = valPair.first
            i = valPair.second
        }
        return result
    }

    private fun readQuotedString(src: String, startIndex: Int): Pair<String, Int>? {
        if (startIndex >= src.length || src[startIndex] != '"') return null
        val sb = StringBuilder()
        var i = startIndex + 1
        while (i < src.length) {
            val c = src[i]
            if (c == '\\' && i + 1 < src.length) {
                val next = src[i + 1]
                when (next) {
                    '"', '\\', '/' -> sb.append(next)
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    else -> sb.append(next)
                }
                i += 2
            } else if (c == '"') {
                return sb.toString() to (i + 1)
            } else {
                sb.append(c)
                i++
            }
        }
        return null
    }

    private fun escape(value: String): String {
        val sb = StringBuilder(value.length)
        for (c in value) {
            when (c) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> sb.append(c)
            }
        }
        return sb.toString()
    }
}
