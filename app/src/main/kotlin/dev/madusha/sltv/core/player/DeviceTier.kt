package dev.madusha.sltv.core.player

import android.app.ActivityManager
import android.content.Context

import dev.madusha.sltv.core.player.DeviceTier

/** Runtime memory tier. 2 GB sticks land in LOW: smaller buffers, 720p cap, smaller image cache, no fades. */
enum class DeviceTier {
    LOW, NORMAL;

    companion object {
        @Volatile private var cached: DeviceTier? = null

        /** Hardware doesn't change while the process lives — compute once. */
        fun of(context: Context): DeviceTier = cached ?: compute(context.applicationContext).also { cached = it }

        private fun compute(context: Context): DeviceTier {
            val am = context.getSystemService(ActivityManager::class.java)
            val info = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
            val low = am.isLowRamDevice || info.totalMem < 2_400_000_000L || am.memoryClass <= 128
            return if (low) LOW else NORMAL
        }
    }
}
