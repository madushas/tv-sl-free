package dev.madusha.sltv

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import dev.madusha.sltv.core.player.AudioOption
import dev.madusha.sltv.core.player.textOptions
import dev.madusha.sltv.ui.screens.MenuItem
import dev.madusha.sltv.ui.screens.trackMenuItems
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerMenuItemsTest {
    @Test
    fun audioAndSubtitleRowsWithTheSameLabelGetDistinctKeys() {
        val group = TrackGroup(Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AAC).build())
        val audio = listOf(
            AudioOption("English", selected = true, group = group, index = 0, language = "en"),
            AudioOption("English", selected = false, group = group, index = 1, language = "en"),
        )
        val subtitle = Format.Builder().setSampleMimeType(MimeTypes.TEXT_VTT).setLabel("English").build()
        val text = textOptions(
            Tracks(
                listOf(
                    Tracks.Group(TrackGroup(subtitle), false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(false)),
                ),
            ),
        )

        val keys = trackMenuItems(audio, text, {}, {}, "Audio", "Subtitles").filterIsInstance<MenuItem.Action>().map { it.key }

        assertEquals(listOf("audio:0:English", "audio:1:English", "text:0:Off", "text:1:English"), keys)
    }
}
