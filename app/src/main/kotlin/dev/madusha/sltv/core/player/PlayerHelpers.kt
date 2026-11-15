package dev.madusha.sltv.core.player

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Sleep-timer cycle: Off → 30 → 60 → 90 → until programme ends → Off. */
object SleepSteps {
    /** Sentinel: stop when the programme now on air ends. */
    const val UNTIL_PROGRAMME_END = -1

    fun next(minutes: Int): Int = when (minutes) {
        0 -> 30
        30 -> 60
        60 -> 90
        90 -> UNTIL_PROGRAMME_END
        else -> 0
    }
}

/** Playback-speed cycle: 1x → 1.5x → 2x → 4x → 0.5x → 1x. */
object SpeedSteps {
    fun next(speed: Float): Float = when (speed) {
        1f -> 1.5f
        1.5f -> 2f
        2f -> 4f
        4f -> 0.5f
        else -> 1f
    }
}

/**
 * Best-effort stream-slot heartbeat. The interval is a guess (60 s); the backend doesn't document one.
 * [start] replaces any running beat; a blank token means "this stream has no slot", so nothing runs.
 */
class StreamHeartbeat(
    private val scope: CoroutineScope,
    private val intervalMs: Long = 60_000L,
    private val beat: suspend (String) -> Unit,
) {
    private var job: Job? = null

    fun start(token: String?) {
        stop()
        if (token.isNullOrBlank()) return
        job = scope.launch {
            while (true) {
                delay(intervalMs)
                beat(token)
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }
}
