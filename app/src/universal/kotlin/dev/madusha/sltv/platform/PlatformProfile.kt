package dev.madusha.sltv.platform

/** Android 7+ build: conservative for weak SoCs / small RAM. */
object PlatformProfile {
    const val NAME = "universal (Android 7+)"
    const val MAX_VIDEO_HEIGHT = 1080
    const val MIN_BUFFER_MS = 3_000
    const val MAX_BUFFER_MS = 12_000
    const val START_BUFFER_MS = 1_000
    const val REBUFFER_MS = 2_500
}
