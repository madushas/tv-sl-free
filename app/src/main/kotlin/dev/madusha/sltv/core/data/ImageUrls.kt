package dev.madusha.sltv.core.data

import dev.madusha.sltv.core.network.ApiPaths

/** Image sizes from FEATURE_SPECS §4 (278x156 stills, 363x204 channel cards). */
object ImageUrls {
    fun channel(imageId: Long) = ApiPaths.image(imageId, 363, 204)
    fun show(imageId: Long) = ApiPaths.image(imageId, 278, 156)
    fun showLarge(imageId: Long) = ApiPaths.image(imageId, 556, 312)
}
