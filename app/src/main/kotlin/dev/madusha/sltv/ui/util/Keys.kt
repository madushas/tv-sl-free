package dev.madusha.sltv.ui.util

import androidx.compose.ui.input.key.KeyEvent

/**
 * The Android `KEYCODE_*` value of a Compose key event.
 *
 * Do NOT use `event.key.keyCode.toInt()` for this: `Key.keyCode` is Compose's own packed Long, not the
 * Android key code, so comparing it with `KeyEvent.KEYCODE_*` never matches (that broke every remote key in 0.3.2-0.4.2).
 */
val KeyEvent.androidKeyCode: Int get() = nativeKeyEvent.keyCode
