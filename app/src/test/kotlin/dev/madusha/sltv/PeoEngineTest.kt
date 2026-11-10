package dev.madusha.sltv

import dev.madusha.sltv.core.network.CachePolicy
import dev.madusha.sltv.core.network.CacheRule
import dev.madusha.sltv.core.provider.TvProvider
import dev.madusha.sltv.core.provider.peo.PeoApiConfig
import dev.madusha.sltv.core.provider.peo.PeoMappers
import dev.madusha.sltv.core.provider.peo.PeoSeed
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PeoEngineTest {
    private fun parse(s: String) = Json.parseToJsonElement(s)

    private val item = """{"id":2001,"slug":"live-derana-tv","mediaType":"LIVE_CHANNEL","title":{"titleEn":"TV Derana"},
        "posterUrl":"https://img.example/p.webp","monetization":{"freeClientPackage":[{"id":16}]}}"""
    private val paid = """{"id":2002,"slug":"paid-one","mediaType":"LIVE_CHANNEL","title":{"titleEn":"Paid"},
        "monetization":{"freeClientPackage":[{"id":3}]}}"""

    @Test fun catalogue_bothRailShapes_flattenToLiveChannels() {
        val shapeA = parse("""{"categories":[{"content":[$item,$paid,{"mediaType":"MOVIE","id":9,"slug":"m"}]}]}""")
        val shapeB = parse("""{"categories":{"content":[{"mediaList":[$item,$paid]}]}}""")
        listOf(shapeA, shapeB).forEach { root ->
            val out = PeoMappers.liveChannels(root)
            assertEquals(listOf("live-derana-tv", "paid-one"), out.map { it.slug })
            assertTrue(out.first().free)
            assertFalse(out.last().free)
            assertEquals("TV Derana", out.first().name)
        }
    }

    @Test fun cdnUrl_andClearHlsRule() {
        val ok = PeoMappers.cdnUrl(parse("""{"data":{"cdnUrl":"https://str001.peotv.lk/ndrm/live/derana/master.m3u8"}}"""))
        assertEquals("https://str001.peotv.lk/ndrm/live/derana/master.m3u8", ok)
        assertTrue(PeoMappers.isClearHls(ok!!))
        assertFalse(PeoMappers.isClearHls("https://cdn.example/drmchtr1/x/manifest.mpd"))
        assertNull(PeoMappers.cdnUrl(parse("""{"cdnUrl":"not a url"}""")))
    }

    @Test fun epg_mergesDatabaseAndUpcoming_withOffsetTimes() {
        val root = parse(
            """{"databaseSchedules":{"2026-11-05":[{"title":"News","startDateTime":"2026-11-05T20:00:00+05:30","endDateTime":"2026-11-05T21:00:00+05:30","synopsis":"S","genre":"News"}]},
               "upcomingSchedules":{"2026-11-06":[{"title":"Drama","startDateTime":"2026-11-06T20:00:00+05:30","endDateTime":"2026-11-06T20:30:00+05:30"}]}}""",
        )
        val shows = PeoMappers.epg(root)
        assertEquals(listOf("News", "Drama"), shows.map { it.title })
        // 20:00+05:30 == 14:30Z — the offset must be honoured, not assumed UTC
        assertEquals(java.time.Instant.parse("2026-11-05T14:30:00Z").toEpochMilli(), shows.first().startMs)
        assertEquals("News", shows.first().genre)
    }

    @Test fun channelIds_areStable_unique_andClearOfDialogIds() {
        val ids = PeoSeed.entries().map { PeoApiConfig.channelId(it.slug) }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(ids.all { it > PeoApiConfig.ID_BASE })
        assertEquals(PeoApiConfig.channelId("itn-live"), PeoApiConfig.channelId("itn-live"))
    }

    @Test fun seed_isTheNineteenClearHlsChannels() {
        val seed = PeoSeed.entries()
        assertEquals(19, seed.size)
        assertTrue(seed.all { PeoMappers.isClearHls(it.streamUrl) })
    }

    @Test fun cachePolicy_peoHosts() {
        val h = "content-detail.livestreaminfo.com"
        assertEquals(CacheRule.MaxAge(20 * 60), CachePolicy.forRequest("GET", h, "/live-channels/x/epg/window"))
        assertEquals(CacheRule.MaxAge(24 * 3600), CachePolicy.forRequest("GET", h, "/api/content-details/by-slug/x"))
        assertEquals(CacheRule.MaxAge(24 * 3600), CachePolicy.forRequest("GET", "screen.livestreaminfo.com", "/screen/46"))
        assertEquals(CacheRule.NoStore, CachePolicy.forRequest("POST", "auth.livestreaminfo.com", "/auth/v2/guest"))
        // Dialog hosts keep their own rules
        assertEquals(CacheRule.MaxAge(6 * 3600), CachePolicy.forRequest("GET", "api1.viu.lk", "/api/client/v2/default/shows/grid"))
    }

    @Test fun providers_roundTripAndDefaultToDialog() {
        assertEquals(TvProvider.PEO_PUBLIC, TvProvider.fromId("peo_public"))
        assertEquals(TvProvider.DIALOG, TvProvider.fromId(null))
        assertEquals(TvProvider.DIALOG, TvProvider.fromId("garbage"))
        assertFalse(TvProvider.PEO_PUBLIC.requiresLogin)
        assertFalse(TvProvider.PEO_PUBLIC.supportsCatchUp)
    }
}
