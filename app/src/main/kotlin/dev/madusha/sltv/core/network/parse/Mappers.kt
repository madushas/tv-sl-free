package dev.madusha.sltv.core.network.parse

import dev.madusha.sltv.core.network.dto.AgeRatingDto
import dev.madusha.sltv.core.network.dto.BatchLinkDto
import dev.madusha.sltv.core.network.dto.CategoryDto
import dev.madusha.sltv.core.network.dto.DeviceInfoDto
import dev.madusha.sltv.core.network.dto.EpgShowDto
import dev.madusha.sltv.core.network.dto.LiveLinkDto
import dev.madusha.sltv.core.network.dto.ShowInfoDto
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull


object EpgMapper {
    fun parse(root: JsonElement): List<EpgShowDto> {
        val out = mutableListOf<EpgShowDto>()
        walk(root, null, out, 0)
        return out.distinctBy { it.channelId to it.startMs }
    }

    private fun walk(el: JsonElement, ctx: Long?, out: MutableList<EpgShowDto>, depth: Int) {
        if (depth > 8) return
        when (el) {
            is JsonArray -> el.forEach { walk(it, ctx, out, depth + 1) }
            is JsonObject -> {
                val show = toShow(el, ctx)
                if (show != null) {
                    out += show
                    return
                }
                el.forEach { (k, v) ->
                    val keyId = k.toLongOrNull() ?: k.removePrefix("channel").toLongOrNull()
                    walk(v, keyId ?: ctx, out, depth + 1)
                }
            }
            else -> Unit
        }
    }

    private val START_RE = Regex("^(start|begin)", RegexOption.IGNORE_CASE)
    private val END_RE = Regex("^(end|stop)", RegexOption.IGNORE_CASE)
    private val START_KEYS = listOf("start_time", "start", "start_date", "begin", "start_at", "startTime")
    private val END_KEYS = listOf("end_time", "end", "end_date", "stop", "end_at", "endTime")

    private fun text(v: JsonElement?): String? = (v as? JsonPrimitive)?.contentOrNull

    /** Documented key names first; otherwise ANY key that looks like start/end and holds a parseable time. */
    private fun timeOf(o: JsonObject, exact: List<String>, re: Regex): Long? =
        exact.firstNotNullOfOrNull { k -> text(o[k])?.let(TimeParser::parse) }
            ?: o.entries.firstNotNullOfOrNull { (k, v) -> if (re.containsMatchIn(k)) text(v)?.let(TimeParser::parse) else null }

    private fun titleOf(o: JsonObject): String? =
        o.string("title", "name", "program_title", "show_title", "programme")
            ?: o.entries.firstNotNullOfOrNull { (k, v) -> if (k.contains("title", ignoreCase = true)) text(v)?.takeIf { it.isNotBlank() } else null }

    private fun toShow(o: JsonObject, ctx: Long?): EpgShowDto? {
        val title = titleOf(o) ?: return null
        val start = timeOf(o, START_KEYS, START_RE) ?: return null
        val end = timeOf(o, END_KEYS, END_RE) ?: return null
        val channel = o.long("channel_id", "channelId", "channel") ?: ctx ?: return null
        if (end <= start) return null
        return EpgShowDto(channel, title, o.string("description", "desc", "synopsis", "short_description"), start, end, o.long("show_id", "id"))
    }
}

object LiveLinkMapper {
    private val MPD = Regex("""^https?://\S+?\.mpd(?:[?#]\S*)?$""", RegexOption.IGNORE_CASE)
    private val KEY_HINT = Regex("url|stream|manifest|mpd|link|src", RegexOption.IGNORE_CASE)

    /** Single live link, VOD/catch-up link, or any object carrying a manifest URL (shape-tolerant). */
    fun parse(root: JsonElement): LiveLinkDto? {
        val stream = findManifest(root) ?: return null
        val license = (root.findKey("wv_license_proxy_url") as? JsonPrimitive)?.contentOrNull
        val widevine = (root.findKey("drm") as? JsonObject)?.bool("widevine") ?: (license != null)
        val limit = (root.findKey("limit_token") as? JsonPrimitive)?.contentOrNull
        val start = (root.findKey("start") as? JsonPrimitive)?.contentOrNull?.let(TimeParser::parse)
        val end = (root.findKey("end") as? JsonPrimitive)?.contentOrNull?.let(TimeParser::parse)
        return LiveLinkDto(stream, license, widevine, limit, start, end)
    }

    /**
     * GET live/channels (batch): `data` = [{channel_uid, status, url_cm:{url, drm, wv_license_proxy_url, limit_token}}].
     * Entries with status != "OK" or a null url are kept (so the UI can say WHY) with link = null.
     */
    fun parseBatch(root: JsonElement): List<BatchLinkDto> {
        val arr = (root.findKey("data") as? JsonArray) ?: (root as? JsonArray) ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val uid = o.string("channel_uid", "uid") ?: return@mapNotNull null
            val status = o.string("status") ?: "UNKNOWN"
            val cm = o["url_cm"] as? JsonObject
            val link = if (status.equals("OK", ignoreCase = true) && cm != null && cm.string("url") != null) parse(cm) else null
            BatchLinkDto(uid, status, link)
        }
    }

    /** The manifest key name is unconfirmed, so find any .mpd URL, preferring URL-ish key names. */
    fun findManifest(root: JsonElement): String? {
        var bestScore = 0
        var bestUrl: String? = null
        fun visit(el: JsonElement, key: String?, depth: Int) {
            if (depth > 8) return
            when (el) {
                is JsonObject -> el.forEach { (k, v) -> visit(v, k, depth + 1) }
                is JsonArray -> el.forEach { visit(it, key, depth + 1) }
                is JsonPrimitive -> {
                    val s = el.contentOrNull
                    if (s != null && el.isString && MPD.matches(s)) {
                        val score = if (key != null && KEY_HINT.containsMatchIn(key)) 2 else 1
                        if (score > bestScore) {
                            bestScore = score
                            bestUrl = s
                        }
                    }
                }
            }
        }
        visit(root, null, 0)
        return bestUrl
    }
}

object ShowInfoMapper {
    /** GET v2/shows/info -> data: [{id, uid, desc, subtitle, image_id, age_rating_id, blocked, blocked_device_class}] */
    fun parse(root: JsonElement): List<ShowInfoDto> {
        val arr = (root.findKey("data") as? JsonArray) ?: (root as? JsonArray) ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val id = o.long("id") ?: return@mapNotNull null
            val blocked = o.string("blocked")?.let { !it.equals("NONE", ignoreCase = true) } ?: false
            val classes = (o["blocked_device_class"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.uppercase() }.orEmpty()
            ShowInfoDto(
                id = id,
                uid = o.string("uid"),
                description = o.string("desc", "description"),
                subtitle = o.string("subtitle"),
                imageId = o.long("image_id", "still_img_id", "cover_img_id"),
                ageRatingId = o.long("age_rating_id"),
                blockedForTv = blocked && (classes.isEmpty() || "TV" in classes),
            )
        }
    }
}

object AgeRatingMapper {
    /** GET v1/age_ratings -> data: [{id, system, value, min_age}] */
    fun parse(root: JsonElement): List<AgeRatingDto> {
        val arr = (root.findKey("data") as? JsonArray) ?: (root as? JsonArray) ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            AgeRatingDto(o.long("id") ?: return@mapNotNull null, o.string("system") ?: "", o.string("value") ?: "", o.int("min_age") ?: 0)
        }
    }
}

object DeviceMapper {
    fun parse(root: JsonElement): List<DeviceInfoDto> {
        val arr = (root.findKey("data") as? JsonArray) ?: (root as? JsonArray) ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            DeviceInfoDto(
                id = o.string("id", "device_id"),
                uid = o.string("uid", "device_uid", "serial_no", "device"),
                label = o.string("name", "device_name", "model", "alias", "device_type"),
                deviceClass = o.string("device_class", "class", "type"),
            )
        }
    }
}

/**
 * categories/channels shape is unconfirmed. Accepts any nesting where an object has a name/title AND a list of
 * channel ids (numbers or {id}) under channels/channel_ids/items; leaf-level groupings win. Unknown shape → empty
 * (the Live screen then simply shows no category chips).
 */
object CategoryMapper {
    private val LIST_KEYS = listOf("channels", "channel_ids", "channel_list", "items")

    fun parse(root: JsonElement): List<CategoryDto> {
        val out = mutableListOf<CategoryDto>()
        fun visit(el: JsonElement, depth: Int) {
            if (depth > 6) return
            when (el) {
                is JsonArray -> el.forEach { visit(it, depth + 1) }
                is JsonObject -> {
                    val name = el.string("name", "title", "uid")
                    val ids = idsOf(el)
                    if (name != null && ids.isNotEmpty()) out += CategoryDto(name, ids)
                    el.values.forEach { v -> if (v is JsonArray || v is JsonObject) visit(v, depth + 1) }
                }
                else -> Unit
            }
        }
        visit(root, 0)
        return out.distinctBy { it.name }
    }

    private fun idsOf(o: JsonObject): Set<Long> {
        for (k in LIST_KEYS) {
            val arr = o[k] as? JsonArray ?: continue
            val ids = arr.mapNotNull { e -> (e as? JsonPrimitive)?.longOrNull ?: (e as? JsonObject)?.long("id", "channel_id") }
            if (ids.isNotEmpty()) return ids.toSet()
        }
        return emptySet()
    }
}
