package dev.madusha.sltv

import dev.madusha.sltv.core.data.Availability
import dev.madusha.sltv.core.data.CatchUp
import dev.madusha.sltv.core.data.Channel
import dev.madusha.sltv.core.data.EpgEntry
import dev.madusha.sltv.core.network.ApiPaths
import dev.madusha.sltv.core.network.CachePolicy
import dev.madusha.sltv.core.network.CacheRule
import dev.madusha.sltv.core.network.parse.AgeRatingMapper
import dev.madusha.sltv.core.network.parse.EpgMapper
import dev.madusha.sltv.core.network.parse.LiveLinkMapper
import dev.madusha.sltv.core.network.parse.ShowInfoMapper
import dev.madusha.sltv.core.security.Pbkdf2
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeatureSpecsTest {
    private fun parse(s: String) = Json.parseToJsonElement(s)
    private val H = 3_600_000L

    // ---- §7 caching -----------------------------------------------------------------------
    @Test fun cache_liveVodAndPostsAreNeverStored() {
        assertEquals(CacheRule.NoStore, CachePolicy.forRequest("GET", "/api/client/v1/default/users/9/live/channels"))
        assertEquals(CacheRule.NoStore, CachePolicy.forRequest("GET", "/api/client/v1/default/users/9/live/channels/channelone"))
        assertEquals(CacheRule.NoStore, CachePolicy.forRequest("GET", "/api/client/v1/default/users/9/vod/channels/channelone/shows/5"))
        assertEquals(CacheRule.NoStore, CachePolicy.forRequest("POST", "/api/client/v2/global/login"))
    }

    @Test fun cache_ttlsMatchSpec() {
        assertEquals(CacheRule.MaxAge(24 * 3600), CachePolicy.forRequest("GET", "/api/client/v2/default/channels"))
        assertEquals(CacheRule.MaxAge(24 * 3600), CachePolicy.forRequest("GET", "/api/client/v1/default/users/9/packages"))
        assertEquals(CacheRule.MaxAge(24 * 3600), CachePolicy.forRequest("GET", "/api/client/v1/default/age_ratings"))
        assertEquals(CacheRule.MaxAge(24 * 3600), CachePolicy.forRequest("GET", "/api/client/v2/default/shows/info"))
        assertEquals(CacheRule.MaxAge(6 * 3600), CachePolicy.forRequest("GET", "/api/client/v2/default/shows/grid"))
        assertEquals(CacheRule.MaxAge(30 * 24 * 3600, immutable = true), CachePolicy.forRequest("GET", "/api/client/v1/global/images/22849"))
        assertNull(CachePolicy.forRequest("GET", "/api/client/v1/default/something/else"))
    }

    @Test fun endpoints_neverTouchServerFavouritesOrServerPin() {
        ApiPaths.all.forEach { p ->
            assertFalse(p, p.contains("favorite", ignoreCase = true))
            assertFalse(p, Regex("(^|/)pin(/|$)").containsMatchIn(p))
            assertFalse(p, p.contains("parental", ignoreCase = true))
        }
    }

    // ---- §2 batch links -------------------------------------------------------------------
    @Test fun batchLinks_keepStatusAndSkipNullUrls() {
        val root = parse(
            """{"data":[
              {"channel_uid":"channelone","status":"OK","url_cm":{"url":"https://cdn.example/a/index.mpd?jwt=S","wv_license_proxy_url":"https://lic.example/p","drm":{"widevine":true},"limit_token":"LT"}},
              {"channel_uid":"locked","status":"NO_RIGHTS","url_cm":{"url":null}},
              {"channel_uid":"odd","status":"OK","url_cm":{"url":null}}]}""",
        )
        val out = LiveLinkMapper.parseBatch(root).associateBy { it.channelUid }
        assertEquals(3, out.size)
        assertNotNull(out["channelone"]?.link)
        assertEquals("LT", out["channelone"]?.link?.limitToken)
        assertNull(out["locked"]?.link)
        assertEquals("NO_RIGHTS", out["locked"]?.status)
        assertNull(out["odd"]?.link)
    }

    // ---- §4 show info ---------------------------------------------------------------------
    @Test fun grid_usesShowIdKey_notRowId() {
        val g = parse("""[{"id":1,"show_id":127423609,"channel_id":11,"title":"X","start":1793527200,"end":1793530800}]""")
        assertEquals(127423609L, EpgMapper.parse(g).single().showId)
    }

    @Test fun showInfo_blockedOnlyWhenTvListedOrNoClasses() {
        val root = parse(
            """{"data":[
              {"id":1,"uid":"a","desc":"D","image_id":957035,"age_rating_id":3,"blocked":"NONE","blocked_device_class":[]},
              {"id":2,"blocked":"DEVICE","blocked_device_class":["TV"]},
              {"id":3,"blocked":"DEVICE","blocked_device_class":["MOBILE"]}]}""",
        )
        val out = ShowInfoMapper.parse(root).associateBy { it.id }
        assertEquals(957035L, out[1L]?.imageId)
        assertEquals("D", out[1L]?.description)
        assertFalse(out[1L]!!.blockedForTv)
        assertTrue(out[2L]!!.blockedForTv)
        assertFalse(out[3L]!!.blockedForTv)
    }

    @Test fun ageRatings_parse() {
        val r = AgeRatingMapper.parse(parse("""{"data":[{"id":3,"system":"LK","value":"U","min_age":0},{"id":9,"system":"LK","value":"A18","min_age":18}]}"""))
        assertEquals(listOf(0, 18), r.map { it.minAge })
    }

    // ---- §3 catch-up availability ---------------------------------------------------------
    private fun ch(ts: Boolean = true, hours: Int = 72) = Channel(1, "channelone", "One", null, 1, true, ts, hours)
    private fun show(startAgoH: Double, lenH: Double = 1.0, now: Long, blocked: Boolean = false) =
        EpgEntry(1, "S", null, now - (startAgoH * H).toLong(), now - (startAgoH * H).toLong() + (lenH * H).toLong(), showId = 5, blocked = blocked)

    @Test fun catchup_rules() {
        val now = 1_800_000_000_000L
        assertEquals(Availability.Available, CatchUp.availability(ch(), show(5.0, now = now), now))
        assertEquals(Availability.NotFinished, CatchUp.availability(ch(), show(0.5, now = now), now)) // still airing
        assertEquals(Availability.Expired, CatchUp.availability(ch(), show(80.0, now = now), now))
        assertEquals(Availability.Unsupported, CatchUp.availability(ch(ts = false), show(5.0, now = now), now))
        assertEquals(Availability.Unsupported, CatchUp.availability(ch(hours = 0), show(5.0, now = now), now))
        assertEquals(Availability.Blocked, CatchUp.availability(ch(), show(5.0, now = now, blocked = true), now))
    }

    // ---- §6 PIN hashing -------------------------------------------------------------------
    @Test fun pbkdf2_matchesRfc7914Vector() {
        val out = Pbkdf2.derive("passwd".toByteArray(), "salt".toByteArray(), iterations = 1, dkLen = 64)
        assertEquals(
            "55ac046e56e3089fec1691c22544b605f94185216dde0465e68b9d57c20dacbc49ca9cccf179b645991664b39d77ef317c71b845b1e30bd509112041d3a19783",
            Pbkdf2.hex(out),
        )
    }

    @Test fun pbkdf2_matchesJcaOnDesktopJvm() {
        val salt = Pbkdf2.unhex("000102030405060708090a0b0c0d0e0f")
        val mine = Pbkdf2.derive("1234".toByteArray(), salt, iterations = 2000)
        val jca = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec("1234".toCharArray(), salt, 2000, 256)).encoded
        assertTrue(Pbkdf2.equal(mine, jca))
        assertEquals("c41892d2ceec337a4279f5fad0221e9c160182318f46d81616410f17ac895a36", Pbkdf2.hex(mine))
    }

    @Test fun pbkdf2_equalIsLengthAndValueSafe() {
        assertTrue(Pbkdf2.equal(byteArrayOf(1, 2), byteArrayOf(1, 2)))
        assertFalse(Pbkdf2.equal(byteArrayOf(1, 2), byteArrayOf(1, 3)))
        assertFalse(Pbkdf2.equal(byteArrayOf(1, 2), byteArrayOf(1)))
    }
}
