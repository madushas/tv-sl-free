package dev.madusha.sltv

import dev.madusha.sltv.ui.screens.bringIntoViewDistance
import org.junit.Assert.assertEquals
import org.junit.Test

class GuideScrollTest {
    private val label = 352f
    private val viewport = 1728f
    private val block = 948f

    @Test
    fun blockAlreadyClearOfLabelDoesNotScroll() {
        assertEquals(0f, bringIntoViewDistance(offset = 400f, size = block, containerSize = viewport, inset = label))
    }

    @Test
    fun blockUnderStickyLabelScrollsContentRight() {
        // Negative distance moves the block right so its start sits at the label inset.
        assertEquals(-307f, bringIntoViewDistance(offset = 45f, size = block, containerSize = viewport, inset = label))
    }

    @Test
    fun blockPastTheRightEdgeScrollsContentLeft() {
        assertEquals(220f, bringIntoViewDistance(offset = 1000f, size = block, containerSize = viewport, inset = label))
    }

    @Test
    fun blockTooWideToFitClearOfLabelAlignsToZero() {
        // It can never fit right of the label, so the inset is dropped rather than oscillating.
        assertEquals(-20f, bringIntoViewDistance(offset = -20f, size = 1600f, containerSize = viewport, inset = label))
        assertEquals(0f, bringIntoViewDistance(offset = 0f, size = 1600f, containerSize = viewport, inset = label))
        assertEquals(272f, bringIntoViewDistance(offset = 400f, size = 1600f, containerSize = viewport, inset = label))
    }
}
