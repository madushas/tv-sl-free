package dev.madusha.sltv

import android.view.KeyEvent
import dev.madusha.sltv.core.player.MediaKeyAction
import dev.madusha.sltv.core.player.mediaKeyAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaKeyActionTest {
    @Test
    fun transportKeysMapToPlayerActions() {
        assertEquals(MediaKeyAction.PLAY_PAUSE, mediaKeyAction(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
        assertEquals(MediaKeyAction.PLAY_PAUSE, mediaKeyAction(KeyEvent.KEYCODE_HEADSETHOOK))
        // Play and pause stay idempotent: the Assistant's "pause" must not resume an already paused stream.
        assertEquals(MediaKeyAction.PLAY, mediaKeyAction(KeyEvent.KEYCODE_MEDIA_PLAY))
        assertEquals(MediaKeyAction.PAUSE, mediaKeyAction(KeyEvent.KEYCODE_MEDIA_PAUSE))
        assertEquals(MediaKeyAction.NEXT, mediaKeyAction(KeyEvent.KEYCODE_MEDIA_NEXT))
        assertEquals(MediaKeyAction.PREVIOUS, mediaKeyAction(KeyEvent.KEYCODE_MEDIA_PREVIOUS))
        assertEquals(MediaKeyAction.REWIND, mediaKeyAction(KeyEvent.KEYCODE_MEDIA_REWIND))
        assertEquals(MediaKeyAction.FAST_FORWARD, mediaKeyAction(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD))
    }

    @Test
    fun channelKeysZapThroughTheSessionToo() {
        assertEquals(MediaKeyAction.NEXT, mediaKeyAction(KeyEvent.KEYCODE_CHANNEL_UP))
        assertEquals(MediaKeyAction.PREVIOUS, mediaKeyAction(KeyEvent.KEYCODE_CHANNEL_DOWN))
    }

    @Test
    fun dpadAndEnterKeysStayWithThePlayerScreen() {
        // A key owned by both dispatchers would act twice, so the session maps none of these.
        assertNull(mediaKeyAction(KeyEvent.KEYCODE_DPAD_CENTER))
        assertNull(mediaKeyAction(KeyEvent.KEYCODE_DPAD_UP))
        assertNull(mediaKeyAction(KeyEvent.KEYCODE_DPAD_DOWN))
        assertNull(mediaKeyAction(KeyEvent.KEYCODE_DPAD_LEFT))
        assertNull(mediaKeyAction(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertNull(mediaKeyAction(KeyEvent.KEYCODE_ENTER))
        assertNull(mediaKeyAction(KeyEvent.KEYCODE_NUMPAD_ENTER))
        assertNull(mediaKeyAction(KeyEvent.KEYCODE_BACK))
    }
}
