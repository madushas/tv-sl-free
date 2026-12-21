package dev.madusha.sltv.ui.util

import android.animation.ValueAnimator
import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import dev.madusha.sltv.core.player.DeviceTier

/**
 * Whether focus effects (scale, glow, tween) should be toned down: a low-tier device, or a
 * system that has animations removed (the "remove animations" accessibility setting).
 */
@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    val animations = remember(context) { systemAnimationsEnabled(context) }
    return reducedMotion(DeviceTier.of(context), animations)
}

/** The policy, pure so it can be unit tested. */
internal fun reducedMotion(tier: DeviceTier, animationsEnabled: Boolean): Boolean =
    tier == DeviceTier.LOW || !animationsEnabled

/**
 * The system animation switch. `ValueAnimator.areAnimatorsEnabled()` is API 26+; the universal
 * flavour supports API 24, where the animator duration scale is the same signal it derives from.
 */
private fun systemAnimationsEnabled(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        ValueAnimator.areAnimatorsEnabled()
    } else {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
    }
