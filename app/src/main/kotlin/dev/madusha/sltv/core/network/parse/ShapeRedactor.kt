package dev.madusha.sltv.core.network.parse

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull


/**
 * Turns a response into a structure-only skeleton: keys and value TYPES, never values.
 * Safe to paste into an issue/chat: tokens, ids, names and URL paths/queries are dropped
 * (URLs keep host, file extension and query parameter NAMES only).
 */
object ShapeRedactor {
    fun skeleton(el: JsonElement, maxDepth: Int = 7): String =
        buildString { write(el, this, 0, maxDepth) }

    private fun write(el: JsonElement, sb: StringBuilder, depth: Int, maxDepth: Int) {
        val pad = "  ".repeat(depth)
        when (el) {
            is JsonObject -> when {
                el.isEmpty() -> sb.append("{}")
                depth >= maxDepth -> sb.append("{…}")
                else -> {
                    sb.append("{\n")
                    el.entries.forEachIndexed { i, (k, v) ->
                        sb.append(pad).append("  \"").append(k).append("\": ")
                        write(v, sb, depth + 1, maxDepth)
                        if (i < el.size - 1) sb.append(',')
                        sb.append('\n')
                    }
                    sb.append(pad).append('}')
                }
            }
            is JsonArray -> if (el.isEmpty()) sb.append("[]") else {
                sb.append("[×").append(el.size).append(' ')
                write(el.first(), sb, depth, maxDepth)
                sb.append(']')
            }
            is JsonNull -> sb.append("null")
            is JsonPrimitive -> sb.append(primitive(el))
        }
    }

    private fun primitive(p: JsonPrimitive): String {
        if (p.isString) {
            val s = p.content
            s.toHttpUrlOrNull()?.let { u ->
                val ext = u.pathSegments.lastOrNull()?.substringAfterLast('.', "")?.takeIf { it.length in 1..5 }
                val q = u.queryParameterNames.joinToString(",")
                return "<url host=${u.host}${ext?.let { " ext=.$it" } ?: ""} query=[$q]>"
            }
            return when {
                s.isEmpty() -> "<empty string>"
                s.all { it.isDigit() } -> "<numeric string>"
                else -> "<string len=${s.length}>"
            }
        }
        return when {
            p.booleanOrNull != null -> "<bool>"
            p.longOrNull != null -> "<int>"
            else -> "<number>"
        }
    }
}
