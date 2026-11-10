package dev.madusha.sltv.core.network.parse

import dev.madusha.sltv.core.network.dto.AgeRatingDto
import dev.madusha.sltv.core.network.dto.BatchLinkDto
import dev.madusha.sltv.core.network.dto.ChannelDto
import dev.madusha.sltv.core.network.dto.EpgShowDto
import dev.madusha.sltv.core.network.dto.LiveLinkDto
import dev.madusha.sltv.core.network.dto.ShowInfoDto
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

object ChannelMapper {
    private val containers = listOf("channels", "items", "data", "results")

    /** Accepts a bare array, an envelope, or categories-containing-channels; de-duplicates by id. */
    fun parse(root: JsonElement): List<ChannelDto> {
        val objs = mutableListOf<JsonObject>()
        collect(root, objs, 0)
        return objs.mapNotNull(::toDto).distinctBy { it.id }
    }

    private fun collect(el: JsonElement, out: MutableList<JsonObject>, depth: Int) {
        if (depth > 6) return
        when (el) {
            is JsonArray -> el.forEach { collect(it, out, depth + 1) }
            is JsonObject -> {
                val nested = containers.firstNotNullOfOrNull { k -> el[k]?.takeIf { it is JsonArray || it is JsonObject } }
                if (nested != null) collect(nested, out, depth + 1) else out += el
            }
            else -> Unit
        }
    }

    private fun toDto(o: JsonObject): ChannelDto? {
        val id = o.long("id", "channel_id", "uid") ?: return null
        val name = o.string("name", "title", "channel_name") ?: return null
        return ChannelDto(
            id = id,
            name = name,
            logoUrl = o.string("logo_url", "logo", "icon", "image"),
            number = o.int("number", "channel_number", "lcn"),
            // Never override the backend's entitlement flag; if the key is absent we cannot know.
            purchased = o.bool("purchased", "is_purchased", "entitled") ?: true,
            parentalHidden = o.bool("parental_hidden", "hidden") ?: false,
        )
    }
}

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
                // Two shapes are seen in the wild for grouped schedules:
                //   map-keyed  : {"11": {"shows": […]}}
                //   list-entry : {"id": 11, "shows": […]}   <- what /shows/grid returns
                // The second one carries the channel id on the entry, not on each show.
                val entryCtx = el.long("channel_id", "channelId", "channel")
                    ?: (if (el["shows"] is JsonArray) el.long("id") else null)
                    ?: ctx
                el.forEach { (k, v) ->
                    val keyId = k.toLongOrNull() ?: k.removePrefix("channel").toLongOrNull()
                    walk(v, keyId ?: entryCtx, out, depth + 1)
                }
            }
            else -> Unit
        }
    }

    private fun time(o: JsonObject, vararg keys: String): Long? =
        keys.firstNotNullOfOrNull { k -> (o[k] as? JsonPrimitive)?.contentOrNull?.let(TimeParser::parse) }

    private fun toShow(o: JsonObject, ctx: Long?): EpgShowDto? {
        val title = o.string("title", "name", "program_title") ?: return null
        val start = time(o, "start_time", "start", "start_date", "begin") ?: return null
        val end = time(o, "end_time", "end", "end_date", "stop") ?: return null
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
