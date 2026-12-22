package dev.madusha.sltv.core.tv.input

import android.media.tv.TvInputService

/**
 * The app as a system TV input: the Live tab and the EPG show the current provider's lineup
 * (published by [TvInputSync]) and its channels play through [FreeTvInputSession].
 *
 * Deliberately in the SAME process as the app (no `android:process`): a session needs the app's
 * container, because the provider link call carries auth headers for some engines.
 */
class FreeTvInputService : TvInputService() {
    override fun onCreateSession(inputId: String): Session = FreeTvInputSession(this)
}
