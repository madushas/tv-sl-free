package dev.madusha.sltv.core.tv.input

import android.app.Activity
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import dev.madusha.sltv.App
import dev.madusha.sltv.AppContainer
import dev.madusha.sltv.R
import dev.madusha.sltv.core.prefs.UserSettings
import dev.madusha.sltv.ui.theme.Dimens
import dev.madusha.sltv.ui.theme.FreeTvTheme
import kotlinx.coroutines.launch

/**
 * Channel setup for [FreeTvInputService]: the system's Live TV settings launch this activity for
 * result. Adding runs one forced sync (lineup + guide) so the Live tab has rows immediately; the
 * running app keeps them fresh afterwards ([AppContainer.startTvInputSync]). The activity finishes
 * with RESULT_OK after a completed action and RESULT_CANCELED when the sync failed, so the TV app's
 * setup flow can continue either way.
 */
class TvInputSetupActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = (application as App).container
        setContent {
            val settings by container.settings.settings.collectAsStateWithLifecycle(initialValue = UserSettings())
            FreeTvTheme(settings.theme) {
                TvInputSetupScreen(container) { success ->
                    setResult(if (success) Activity.RESULT_OK else Activity.RESULT_CANCELED)
                    finish()
                }
            }
        }
    }
}

@Composable
private fun TvInputSetupScreen(c: AppContainer, onDone: (Boolean) -> Unit) {
    val sync = c.tvInputSync
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    var enabled by remember { mutableStateOf(sync.enabled) }
    var busy by remember { mutableStateOf(false) }

    fun add() {
        scope.launch {
            busy = true
            sync.enabled = true
            val count = sync.sync(force = true)
            enabled = true
            busy = false
            val text = when {
                count == null -> c.app.getString(R.string.tv_input_add_failed)
                count == 0 -> c.app.getString(R.string.tv_input_no_channels)
                else -> c.app.resources.getQuantityString(R.plurals.tv_input_added, count, count)
            }
            Toast.makeText(c.app, text, Toast.LENGTH_LONG).show()
            onDone(count != null)
        }
    }

    fun remove() {
        scope.launch {
            busy = true
            sync.clear()
            enabled = false
            busy = false
            Toast.makeText(c.app, R.string.tv_input_removed, Toast.LENGTH_LONG).show()
            onDone(true)
        }
    }

    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = Dimens.SafeH, vertical = Dimens.SafeV),
            verticalArrangement = Arrangement.spacedBy(Dimens.Gap),
        ) {
            Text(stringResource(R.string.tv_input_setup_title), style = MaterialTheme.typography.headlineMedium)
            Text(stringResource(R.string.tv_input_setup_body), style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(Dimens.Gap)) {
                Button(onClick = { add() }, enabled = !busy, modifier = Modifier.focusRequester(focus)) {
                    Text(stringResource(if (enabled) R.string.tv_input_sync else R.string.tv_input_add))
                }
                if (enabled) {
                    Button(onClick = { remove() }, enabled = !busy) {
                        Text(stringResource(R.string.tv_input_remove))
                    }
                }
            }
            when {
                busy -> Text(stringResource(R.string.tv_input_syncing), style = MaterialTheme.typography.bodyMedium)
                enabled -> Text(stringResource(R.string.tv_input_added_state), style = MaterialTheme.typography.bodyMedium)
                else -> Text(stringResource(R.string.tv_input_not_added), style = MaterialTheme.typography.bodyMedium)
            }
        }
        LaunchedEffect(Unit) { focus.requestFocus() }
    }
}
