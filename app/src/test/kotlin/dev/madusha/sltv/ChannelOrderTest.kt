package dev.madusha.sltv

import dev.madusha.sltv.core.data.Channel
import dev.madusha.sltv.core.data.ChannelOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChannelOrderTest {
    private fun ch(id: Long) = Channel(id, "uid$id", "Ch$id", null, id.toInt(), true)

    @Test
    fun emptyOrderKeepsLineup() {
        val list = listOf(ch(1), ch(2), ch(3))
        assertEquals(listOf(1L, 2L, 3L), ChannelOrder.apply(list, emptyList()).map { it.id })
    }

    @Test
    fun savedOrderWinsAndUnlistedKeepLineupOrderAtTheEnd() {
        val list = listOf(ch(1), ch(2), ch(3), ch(4))
        assertEquals(listOf(3L, 1L, 2L, 4L), ChannelOrder.apply(list, listOf(3L, 1L, 2L)).map { it.id })
    }

    @Test
    fun savedIdsThatAreNoLongerVisibleAreIgnored() {
        val list = listOf(ch(1), ch(2))
        assertEquals(listOf(2L, 1L), ChannelOrder.apply(list, listOf(9L, 2L, 1L)).map { it.id })
    }

    @Test
    fun numbersAreNotChanged() {
        val list = listOf(ch(1), ch(2))
        // Ordering only reorders the list; each channel keeps its own number.
        val byId = ChannelOrder.apply(list, listOf(2L, 1L)).associateBy { it.id }
        assertEquals(1, byId[1L]?.number)
        assertEquals(2, byId[2L]?.number)
    }

    @Test
    fun moveUpSwapsWithPrevious() {
        assertEquals(listOf(1L, 3L, 2L), ChannelOrder.moved(listOf(1L, 2L, 3L), 3L, -1))
    }

    @Test
    fun moveDownSwapsWithNext() {
        assertEquals(listOf(2L, 1L, 3L), ChannelOrder.moved(listOf(1L, 2L, 3L), 1L, 1))
    }

    @Test
    fun cannotMovePastEitherEnd() {
        assertNull(ChannelOrder.moved(listOf(1L, 2L), 1L, -1))
        assertNull(ChannelOrder.moved(listOf(1L, 2L), 2L, 1))
        assertNull(ChannelOrder.moved(listOf(1L, 2L), 9L, 1))
    }
}
