package dev.madusha.sltv.core.provider.peo

import kotlinx.serialization.Serializable

/** One playable channel of the PEO free set. */
@Serializable
data class PeoEntry(val slug: String, val name: String, val logoUrl: String?, val streamUrl: String)

/**
 * The known free set, so the app is usable on first launch before the catalogue loads
 * (and offline afterwards). Stream paths are stable; the live catalogue/`by-slug` result always wins over this.
 */
object PeoSeed {
    private const val BASE = "https://str001.peotv.lk/ndrm/live"

    private data class Row(val slug: String, val name: String, val stream: String)

    private val rows = listOf(
        Row("live-derana-tv", "TV Derana", "derana"),
        Row("live-sirasa-tv", "Sirasa TV", "sirasa"),
        Row("live-hiru-tv", "Hiru TV", "hiru"),
        Row("itn-live", "ITN", "itn"),
        Row("siyatha-live-tv", "Siyatha TV", "siyatha"),
        Row("swarnawahini-tv-live", "Swarnavahini", "swarnawahini"),
        Row("rupavahini-live-tv", "Rupavahini", "rupavahini"),
        Row("shakthi-live-tv", "Shakthi TV", "shakthi"),
        Row("vasantham-tv-2026-913", "Vasantham TV", "vasantham"),
        Row("supreme-tv-2026-570", "TNL", "tv-supreme"),
        Row("charana-tv-live", "Charana TV", "charana"),
        Row("event-tv", "Event TV", "event-tv"),
        Row("ada-derana-24-2026-631", "Ada Derana 24", "ada-derana-24"),
        Row("arirang-2026-093", "Arirang", "arirang"),
        Row("the-buddhist-2026-994", "The Buddhist", "buddhist"),
        Row("shraddha-tv-2026-595", "Shraddha TV", "shraddha"),
        Row("verbum-tv-2026-958", "Verbum TV", "verbum"),
        Row("music-plus-2026-446", "Music Plus TV", "music-tv"),
        Row("haritha-tv-2026-318", "Haritha TV", "haritha-tv"),
    )

    fun entries(): List<PeoEntry> = rows.map { PeoEntry(it.slug, it.name, null, "$BASE/${it.stream}/master.m3u8") }
    fun streamFor(slug: String): String? = rows.firstOrNull { it.slug == slug }?.let { "$BASE/${it.stream}/master.m3u8" }
}
