package dev.madusha.sltv.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.madusha.sltv.AppContainer
import dev.madusha.sltv.R
import dev.madusha.sltv.core.network.dto.DeviceInfoDto
import dev.madusha.sltv.ui.appViewModel
import dev.madusha.sltv.ui.components.ErrorRetry
import dev.madusha.sltv.ui.components.ScreenHeader
import dev.madusha.sltv.ui.components.SettingsRow
import dev.madusha.sltv.ui.theme.Dimens
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class DevicesUi(val loading: Boolean = true, val devices: List<DeviceInfoDto> = emptyList(), val error: String? = null, val myId: String = "")

class DevicesViewModel(private val c: AppContainer) : ViewModel() {
    private val _ui = MutableStateFlow(DevicesUi())
    val ui: StateFlow<DevicesUi> = _ui.asStateFlow()

    fun load() {
        viewModelScope.launch {
            _ui.value = DevicesUi(loading = true, myId = c.tokenStore.deviceId())
            c.account.devices().fold(
                onSuccess = { list -> _ui.value = _ui.value.copy(loading = false, devices = list) },
                onFailure = { e -> _ui.value = _ui.value.copy(loading = false, error = e.message ?: c.app.getString(R.string.devices_load_failed)) },
            )
        }
    }
}

/** Read-only on purpose: removing a device would also sign that box out of the account. */
@Composable
fun DevicesScreen() {
    val vm = appViewModel { DevicesViewModel(it) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(Unit) { vm.load() }

    Column(Modifier.fillMaxSize().padding(horizontal = Dimens.SafeH, vertical = Dimens.SafeV)) {
        ScreenHeader(stringResource(R.string.devices_title), subtitle = stringResource(R.string.devices_subtitle))
        when {
            ui.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.devices_loading), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            ui.error != null -> ErrorRetry(ui.error.orEmpty(), onRetry = vm::load)
            ui.devices.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.devices_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else -> LazyColumn(Modifier.focusRestorer()) {
                itemsIndexed(ui.devices, key = { i, _ -> i }) { _, d ->
                    val mine = ui.myId.isNotBlank() && d.uid?.contains(ui.myId, ignoreCase = true) == true
                    SettingsRow(
                        title = d.label ?: stringResource(R.string.devices_device, d.id ?: "").trim(),
                        onClick = {},
                        value = if (mine) stringResource(R.string.devices_this_device) else null,
                        supporting = listOfNotNull(d.deviceClass, d.uid?.take(12)).joinToString(" · ").ifBlank { null },
                        // Read-only row: keep it out of the D-pad order instead of landing on a no-op.
                        modifier = Modifier.focusProperties { canFocus = false },
                    )
                }
            }
        }
    }
}
