package dev.madusha.sltv.core.data

/**
 * Pure rules for the user's channel order. Saved ids come first in saved order; channels the order does not
 * mention keep their lineup order after them. Numbers (remote-control digits) are never changed by ordering.
 */
object ChannelOrder {
    fun apply(channels: List<Channel>, savedIds: List<Long>): List<Channel> {
        if (savedIds.isEmpty()) return channels
        val rank = savedIds.withIndex().associate { (i, id) -> id to i }
        return channels.sortedBy { rank[it.id] ?: Int.MAX_VALUE } // sortedBy is stable
    }

    /** The full order after moving [id] one step (-1 up, +1 down) within [visibleIds]; null when it can't move. */
    fun moved(visibleIds: List<Long>, id: Long, delta: Int): List<Long>? {
        val from = visibleIds.indexOf(id)
        val to = from + delta
        if (from < 0 || to !in visibleIds.indices) return null
        return visibleIds.toMutableList().apply { this[from] = this[to]; this[to] = id }
    }
}
