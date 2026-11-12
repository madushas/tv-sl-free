package dev.madusha.sltv.core.provider.peo

import dev.madusha.sltv.core.network.parse.TimeParser
import dev.madusha.sltv.core.network.parse.findKey
import dev.madusha.sltv.core.network.parse.long
import dev.madusha.sltv.core.network.parse.string
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

data class PeoCatalogItem(val id: Long, val slug: String, val name: String, val posterUrl: String?, val free: Boolean)
/** [replayUrl] = the programme's own VOD HLS (`cdnUrl` in the guide payload), present on past programmes when the token allows. */
data class PeoShow(
    val startMs: Long,
    val endMs: Long,
    val title: String,
    val synopsis: String?,
    val genre: String?,
    val replayUrl: String? = null,
)

/** Pure parsing (no Android types), covered by provider response-shape tests. */
object PeoMappers {

    /**
     * Flattens the supported catalogue rail shapes into LIVE_CHANNEL items.
     */
    fun liveChannels(root: JsonElement): List<PeoCatalogItem> {
        val out = mutableListOf<PeoCatalogItem>()
        fun visit(el: JsonElement, depth: Int) {
            if (depth > 8) return
            when (el) {
                is JsonObject -> {
                    if (el.string("mediaType") == "LIVE_CHANNEL") {
                        toItem(el)?.let { out += it }
                    } else {
                        el.values.forEach { visit(it, depth + 1) }
                    }
                }
                is JsonArray -> el.forEach { visit(it, depth + 1) }
                else -> Unit
            }
        }
        visit(root, 0)
        return out.distinctBy { it.id }
    }

    private fun toItem(o: JsonObject): PeoCatalogItem? {
        val id = o.long("id") ?: return null
        val slug = o.string("slug") ?: return null
        val title = (o["title"] as? JsonObject)?.string("titleEn", "titleSi", "titleTa") ?: o.string("title") ?: slug
        return PeoCatalogItem(
            id = id,
            slug = slug,
            name = title,
            posterUrl = o.string("posterUrl", "posterLandScapeTitleUrl", "posterTitleUrl"),
            free = PeoApiConfig.FREE_PACKAGE_ID in freePackageIds(o),
        )
    }

    private fun freePackageIds(o: JsonObject): Set<Long> {
        val mon = o["monetization"] as? JsonObject ?: o["monetizationResDTO"] as? JsonObject ?: return emptySet()
        val packages = mon["freeClientPackage"] as? JsonArray ?: return emptySet()
        return packages.mapNotNull { (it as? JsonObject)?.long("id") }.toSet()
    }

    /**
     * `{"tokens":{accessToken, accessTokenExpiresAt, refreshToken, …}}` (guest, login, signup and refresh all share it).
     * Located by key anywhere in the tree; [prevRefresh] is kept when the response carries none.
     */
    fun tokens(root: JsonElement, prevRefresh: String? = null): PeoTokens? {
        val t = root.findKey("tokens") as? JsonObject ?: return null
        val access = t.string("accessToken") ?: return null
        val exp = t.string("accessTokenExpiresAt")?.let(TimeParser::parse) ?: (System.currentTimeMillis() + 10 * 60_000L)
        return PeoTokens(access, exp, t.string("refreshToken") ?: prevRefresh)
    }

    /** `cdnUrl` of a content-details response, or null. The stream slug differs from the catalogue slug: never build it. */
    fun cdnUrl(detail: JsonElement): String? =
        (detail.findKey("cdnUrl") as? JsonPrimitive)?.contentOrNull?.takeIf { it.startsWith("http") }

    /** Free channels are clear HLS under /ndrm/; the paid ones are DRM `.mpd` manifests and are skipped. */
    fun isClearHls(url: String): Boolean = "/ndrm/" in url && url.contains(".m3u8", ignoreCase = true)

    /**
     * `{databaseSchedules:{"2026-11-05":[…]}, upcomingSchedules:{…}}` → one sorted list.
     * Timestamps carry +05:30; TimeParser reads the offset (never assume UTC).
     */
    fun epg(root: JsonElement): List<PeoShow> {
        val out = mutableListOf<PeoShow>()
        for (key in listOf("databaseSchedules", "upcomingSchedules")) {
            val days = root.findKey(key) as? JsonObject ?: continue
            for ((_, arr) in days) {
                (arr as? JsonArray)?.forEach { el ->
                    val o = el as? JsonObject ?: return@forEach
                    val start = o.string("startDateTime")?.let(TimeParser::parse) ?: return@forEach
                    val end = o.string("endDateTime")?.let(TimeParser::parse) ?: return@forEach
                    val title = o.string("title") ?: return@forEach
                    val replay = o.string("cdnUrl")?.takeIf { it.startsWith("http") }
                    if (end > start) out += PeoShow(start, end, title, o.string("synopsis"), o.string("genre"), replay)
                }
            }
        }
        return out.distinctBy { it.startMs }.sortedBy { it.startMs }
    }
}
