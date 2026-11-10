package dev.madusha.sltv.core.data

import dev.madusha.sltv.core.network.ApiPaths


/** Image sizes used by the guide and channel cards. */
object ImageUrls {
    fun channel(imageId: Long) = ApiPaths.image(imageId, 363, 204)
    fun show(imageId: Long) = ApiPaths.image(imageId, 278, 156)
}
