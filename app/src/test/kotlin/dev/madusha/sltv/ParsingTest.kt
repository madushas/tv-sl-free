package dev.madusha.sltv

import dev.madusha.sltv.core.data.Channel
import dev.madusha.sltv.core.data.neighborOf
import dev.madusha.sltv.core.network.parse.ChannelMapper
import dev.madusha.sltv.core.network.parse.EpgMapper
import dev.madusha.sltv.core.network.parse.LiveLinkMapper
import dev.madusha.sltv.core.network.parse.ShapeRedactor
import dev.madusha.sltv.core.network.parse.TimeParser
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParsingTest {
    private fun parse(s: String) = Json.parseToJsonElement(s)

    @Test fun channels_fromCategoriesEnvelope_dedupesAndKeepsEntitlementFlag() {
        val root = parse("""{"status":"ok","data":[
            {"name":"News","channels":[{"id":1,"name":"A","number":"5","purchased":true},{"id":2,"name":"B","purchased":false}]},
            {"name":"Sport","channels":[{"id":1,"name":"A","number":5}]}]}""")
        val out = ChannelMapper.parse(root)
        assertEquals(listOf(1L, 2L), out.map { it.id })
        assertEquals(5, out.first().number)
        assertFalse(out.last().purchased)
    }

    @Test fun liveLink_findsManifestUnderAnyKey_andLicenseProxy() {
        val root = parse("""{"data":{"playback":{"x":"https://bpcdn.example/bpk-tv/Ch1/out/index.mpd?auth=SECRET"},
            "drm":{"widevine":true},"wv_license_proxy_url":"https://lic.example/proxy?token=T"}}""")
        val dto = LiveLinkMapper.parse(root)
        assertNotNull(dto)
        assertTrue(dto!!.streamUrl.contains("index.mpd"))
        assertEquals("https://lic.example/proxy?token=T", dto.licenseUrl)
        assertTrue(dto.widevine)
    }

    @Test fun liveLink_prefersUrlishKeyNames() {
        val root = parse("""{"a":"https://x.example/other.mpd","stream_url":"https://x.example/right.mpd"}""")
        assertEquals("https://x.example/right.mpd", LiveLinkMapper.findManifest(root))
    }

    @Test fun liveLink_noManifest_isNull() {
        assertNull(LiveLinkMapper.parse(parse("""{"wv_license_proxy_url":"https://l.example/p"}""")))
    }

    @Test fun epg_keyedByChannelId_and_flatList() {
        val keyed = parse("""{"data":{"12":[{"title":"Show","start_time":"2026-11-01T10:00:00Z","end_time":"2026-11-01T11:00:00Z"}]}}""")
        assertEquals(12L, EpgMapper.parse(keyed).single().channelId)
        val flat = parse("""[{"channel_id":7,"title":"X","start":1793527200,"end":1793530800}]""")
        val show = EpgMapper.parse(flat).single()
        assertEquals(7L, show.channelId)
        assertEquals(1793527200_000L, show.startMs)
    }

    @Test fun time_formats() {
        assertEquals(TimeParser.parse("2026-11-01T10:00:00Z"), TimeParser.parse("2026-11-01T15:30:00+05:30"))
        assertEquals(1_700_000_000_000L, TimeParser.parse("1700000000"))
        assertEquals(1_700_000_000_000L, TimeParser.parse("1700000000000"))
        assertNull(TimeParser.parse("not a time"))
    }

    @Test fun redactor_neverLeaksValues() {
        val root = parse("""{"access_token":"eyJSECRETSECRET","user_id":123456,"url":"https://h.example/a/b/index.mpd?auth=SECRET","ok":true}""")
        val sk = ShapeRedactor.skeleton(root)
        assertFalse(sk.contains("SECRET"))
        assertFalse(sk.contains("123456"))
        assertTrue(sk.contains("host=h.example"))
        assertTrue(sk.contains("query=[auth]"))
        assertTrue(sk.contains("<bool>"))
    }

    // Regression: /shows/grid returns {"data":[{"id":<channelId>,"shows":[…]}]} — the channel id is
    // on the ENTRY. The mapper used to look for it only on a map key, so every show was dropped.
    @Test fun epg_gridListEntries_carryChannelIdFromTheEntry() {
        val root = parse("""{"status":"ok","data":[
            {"id":11,"shows":[
              {"id":1,"uid":"101-1","start":"2026-11-05T17:30:00.000Z","end":"2026-11-05T18:30:00.000Z","title":"World Wide","min_age":0,"image_id":956323,"blocked":"NONE"},
              {"id":2,"uid":"101-2","start":"2026-11-05T18:30:00.000Z","end":"2026-11-05T19:30:00.000Z","title":"News","min_age":0}]},
            {"id":12,"shows":[
              {"id":3,"uid":"102-1","start":"2026-11-05T18:00:00.000Z","end":"2026-11-05T19:00:00.000Z","title":"Sports"}]}]}""")
        val out = EpgMapper.parse(root)
        assertEquals(3, out.size)
        assertEquals(listOf(11L, 11L, 12L), out.map { it.channelId })
        assertEquals("World Wide", out.first().title)
        assertEquals(1L, out.first().showId) // showId comes from the SHOW's id, not the entry's channel id
        assertTrue(out.all { it.endMs > it.startMs })
    }

    @Test fun epg_mapKeyedShape_stillWorks() {
        val root = parse("""{"data":{"11":{"shows":[{"id":5,"start":1793900000,"end":1793903600,"title":"Map Shape"}]}}}""")
        val out = EpgMapper.parse(root)
        assertEquals(1, out.size)
        assertEquals(11L, out.first().channelId)
        assertEquals("Map Shape", out.first().title)
    }

    @Test fun zapping_wrapsAround() {
        val l = (1L..3L).map { Channel(it, "c$it", "Channel $it", null, it.toInt(), true) }
        assertEquals(1L, l.neighborOf(3, +1)?.id)
        assertEquals(3L, l.neighborOf(1, -1)?.id)
        assertEquals(1L, l.neighborOf(null, +1)?.id)
    }
}
