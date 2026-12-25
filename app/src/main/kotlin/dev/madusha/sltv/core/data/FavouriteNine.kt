package dev.madusha.sltv.core.data

const val FAVOURITE_SLOTS = 9

/**
 * The channels on the OK screen. Favourites in LINEUP order (not newest-first), so a channel keeps its
 * place and can be found from memory; spare slots are filled with the rest of the lineup.
 */
fun favouriteNine(lineup: List<Channel>, favouriteIds: Set<Long>): List<Channel> {
    val (favourites, others) = lineup.partition { it.id in favouriteIds }
    return (favourites + others).take(FAVOURITE_SLOTS)
}

/** The channels around [currentId], laid out like the keys that reach them: UP, the current one, DOWN. */
fun zapStack(lineup: List<Channel>, currentId: Long): List<Channel> {
    val current = lineup.firstOrNull { it.id == currentId } ?: return emptyList()
    return listOfNotNull(lineup.neighborOf(currentId, 1), current, lineup.neighborOf(currentId, -1)).distinctBy { it.id }
}
