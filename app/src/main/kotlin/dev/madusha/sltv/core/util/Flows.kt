package dev.madusha.sltv.core.util

import dev.madusha.sltv.core.util.stateInUi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn


/**
 * UI state holder: starts collecting when a screen subscribes, keeps the upstream alive for 5 s after the
 * last subscriber leaves (survives config changes / quick tab flips, but stops Room + tickers when idle).
 */
fun <T> Flow<T>.stateInUi(scope: CoroutineScope, initial: T): StateFlow<T> =
    stateIn(scope, SharingStarted.WhileSubscribed(5_000), initial)
