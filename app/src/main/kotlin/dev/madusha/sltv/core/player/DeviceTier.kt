package dev.madusha.sltv.core.player

import android.app.ActivityManager
import android.content.Context

/** Runtime memory tier. 2 GB sticks land in LOW: smaller buffers, 720p cap, smaller image cache. */
enum class DeviceTier { LOW, NORMAL;
    companion object {
        fun of(context: Context): DeviceTier {
            val am = context.getSystemService(ActivityManager::class.java)
            val info = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
            val low = am.isLowRamDevice || info.totalMem < 2_400_000_000L || am.memoryClass <= 128
            return if (low) LOW else NORMAL
        }
    }
}
