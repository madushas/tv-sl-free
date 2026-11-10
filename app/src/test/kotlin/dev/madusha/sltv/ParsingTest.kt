package dev.madusha.sltv

import dev.madusha.sltv.core.data.Channel
import dev.madusha.sltv.core.data.neighborOf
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

    @Test fun zapping_wrapsAround() {
        val l = (1L..3L).map { Channel(it, "c$it", "Channel $it", null, it.toInt(), true) }
        assertEquals(1L, l.neighborOf(3, +1)?.id)
        assertEquals(3L, l.neighborOf(1, -1)?.id)
        assertEquals(1L, l.neighborOf(null, +1)?.id)
    }

    @Test fun time_offsetWithoutColon_andSpaceSeparator() {
        assertEquals(TimeParser.parse("2026-11-01T10:00:00Z"), TimeParser.parse("2026-11-01 15:30:00+0530"))
        assertNull(TimeParser.parse("12345")) // an id, not a timestamp
    }

    @Test fun epg_unknownKeyNames_stillRecognised() {
        val root = parse("""{"data":{"7":[{"programme_title":"Late News","starts_at":"2026-11-01 15:30:00+0530","stop_time":"2026-11-01T11:00:00Z"}]}}""")
        val show = EpgMapper.parse(root).single()
        assertEquals(7L, show.channelId)
        assertEquals("Late News", show.title)
    }
}
