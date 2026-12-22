package dev.madusha.sltv

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import dev.madusha.sltv.core.player.textOptions
import dev.madusha.sltv.ui.screens.PlayerState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextTrackOptionsTest {
    // Format normalizes a language through android.text.TextUtils, which the JVM test stubs default (see build.gradle.kts).
    private fun format(label: String? = null, language: String? = null) = Format.Builder()
        .setSampleMimeType(MimeTypes.TEXT_VTT)
        .setLabel(label)
        .setLanguage(language)
        .build()

    private fun textGroup(formats: List<Format>, selected: Int? = null) = Tracks.Group(
        TrackGroup(*formats.toTypedArray()),
        /* adaptiveSupported = */ false,
        IntArray(formats.size) { C.FORMAT_HANDLED },
        BooleanArray(formats.size) { it == selected },
    )

    @Test
    fun noTextTracksLeavesOnlyOffSelected() {
        val options = textOptions(Tracks.EMPTY)
        assertEquals(listOf("Off"), options.map { it.label })
        assertTrue(options.single().selected)
        assertFalse(PlayerState().captionsOn)
    }

    @Test
    fun listsTextTracksAndMarksThePlayingOne() {
        val options = textOptions(Tracks(listOf(textGroup(listOf(format("English"), format("Spanish")), selected = 1))))
        assertEquals(listOf("Off", "English", "Spanish"), options.map { it.label })
        assertEquals(listOf(false, false, true), options.map { it.selected })
        assertTrue(PlayerState(text = options).captionsOn)
    }

    @Test
    fun offIsSelectedWhenNoTrackIsPlaying() {
        val options = textOptions(Tracks(listOf(textGroup(listOf(format("English"))))))
        assertTrue(options.first().selected)
        assertFalse(PlayerState(text = options).captionsOn)
    }

    @Test
    fun ignoresAudioAndUnsupportedGroups() {
        val audio = Tracks.Group(
            TrackGroup(Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AAC).build()),
            /* adaptiveSupported = */ false,
            intArrayOf(C.FORMAT_HANDLED),
            booleanArrayOf(true),
        )
        val unsupported = Tracks.Group(
            TrackGroup(format("English")),
            /* adaptiveSupported = */ false,
            intArrayOf(C.FORMAT_UNSUPPORTED_TYPE),
            booleanArrayOf(false),
        )
        val options = textOptions(Tracks(listOf(audio, unsupported)))
        assertEquals(listOf("Off"), options.map { it.label })
    }

    @Test
    fun unlabelledAndDuplicateTracksGetDistinctLabels() {
        val options = textOptions(Tracks(listOf(textGroup(listOf(format(), format(), format("English"), format("English"))))))
        assertEquals(listOf("Off", "Subtitles", "Subtitles (2)", "English", "English (2)"), options.map { it.label })
    }

    @Test
    fun languageNamesTheTrackWhenItHasNoLabel() {
        val options = textOptions(Tracks(listOf(textGroup(listOf(format(language = "en"))))))
        assertEquals(listOf("Off", "English"), options.map { it.label })
        assertEquals("en", options[1].language)
    }
}
