package dev.madusha.sltv.core.network.parse

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull


/*
 * Tolerant accessors. Several response shapes are still unconfirmed (see DEVELOPER_GUIDE.md),
 * so mappers try the documented/likely key first and a few aliases after it.
 * Settings -> Diagnostics shows the real (values-redacted) shape so the aliases can be pruned.
 */

fun JsonObject.string(vararg keys: String): String? =
    keys.firstNotNullOfOrNull { k -> (this[k] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } }

fun JsonObject.long(vararg keys: String): Long? = keys.firstNotNullOfOrNull { k ->
    (this[k] as? JsonPrimitive)?.let { it.longOrNull ?: it.contentOrNull?.trim()?.toLongOrNull() }
}

fun JsonObject.int(vararg keys: String): Int? = keys.firstNotNullOfOrNull { k ->
    (this[k] as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.trim()?.toIntOrNull() }
}

fun JsonObject.bool(vararg keys: String): Boolean? = keys.firstNotNullOfOrNull { k ->
    (this[k] as? JsonPrimitive)?.let { p ->
        p.booleanOrNull ?: when (p.contentOrNull?.trim()?.lowercase()) {
            "true", "1", "yes" -> true
            "false", "0", "no" -> false
            else -> null
        }
    }
}

/** Depth-first search for the first value stored under [key]. */
fun JsonElement.findKey(key: String, depth: Int = 0): JsonElement? {
    if (depth > 8) return null
    return when (this) {
        is JsonObject -> this[key] ?: values.firstNotNullOfOrNull { it.findKey(key, depth + 1) }
        is JsonArray -> firstNotNullOfOrNull { it.findKey(key, depth + 1) }
        else -> null
    }
}
