package dev.madusha.sltv

import dev.madusha.sltv.core.data.Channel
import dev.madusha.sltv.core.data.favouriteNine
import dev.madusha.sltv.core.data.zapStack
import org.junit.Assert.assertEquals
import org.junit.Test

class FavouriteNineTest {
    private fun ch(id: Long) = Channel(id, "uid$id", "Ch$id", null, id.toInt(), true)
    private val lineup = (1L..12L).map(::ch)
    private fun ids(favourites: Set<Long>, from: List<Channel> = lineup) = favouriteNine(from, favourites).map { it.id }

    @Test
    fun favouritesComeFirstInLineupOrderThenTheRestFillsUp() {
        assertEquals(listOf(5L, 11L, 1L, 2L, 3L, 4L, 6L, 7L, 8L), ids(setOf(11L, 5L)))
    }

    @Test
    fun withoutFavouritesItIsTheStartOfTheLineup() {
        assertEquals((1L..9L).toList(), ids(emptySet()))
    }

    @Test
    fun onlyTheFirstNineFavouritesFit() {
        assertEquals((3L..11L).toList(), ids((3L..12L).toSet()))
    }

    @Test
    fun hiddenOrRemovedFavouritesAndShortLineupsAreSafe() {
        assertEquals(listOf(2L, 1L), ids(setOf(99L, 2L), listOf(ch(1), ch(2))))
        assertEquals(emptyList<Long>(), ids(setOf(1L), emptyList()))
    }

    @Test
    fun zapStackReadsTopDownAsUpCurrentDownAndWraps() {
        fun stack(id: Long, from: List<Channel> = lineup) = zapStack(from, id).map { it.id }
        assertEquals(listOf(6L, 5L, 4L), stack(5))
        assertEquals(listOf(1L, 12L, 11L), stack(12))
        assertEquals(listOf(2L, 1L, 12L), stack(1))
        assertEquals(listOf(2L, 1L), stack(1, listOf(ch(1), ch(2))))
        assertEquals(emptyList<Long>(), stack(99))
    }
}
