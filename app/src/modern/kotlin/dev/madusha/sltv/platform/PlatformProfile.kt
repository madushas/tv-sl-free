package dev.madusha.sltv.platform

/** Android 12+ build: room for 4K and larger live buffers. */
object PlatformProfile {
    const val NAME = "modern (Android 12+)"
    const val MAX_VIDEO_HEIGHT = 2160
    const val MIN_BUFFER_MS = 4_000
    const val MAX_BUFFER_MS = 20_000
    const val START_BUFFER_MS = 750
    const val REBUFFER_MS = 2_000
}
