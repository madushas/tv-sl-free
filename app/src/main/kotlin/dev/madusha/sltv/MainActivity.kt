package dev.madusha.sltv

import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.tv.material3.Surface
import dev.madusha.sltv.core.prefs.UserSettings
import dev.madusha.sltv.core.provider.TvProvider
import dev.madusha.sltv.core.provider.WatchNextMapping
import dev.madusha.sltv.ui.LocalContainer
import dev.madusha.sltv.ui.components.OfflineBanner
import dev.madusha.sltv.ui.components.ToastHost
import dev.madusha.sltv.ui.nav.AppViewModel
import dev.madusha.sltv.ui.nav.Screen
import dev.madusha.sltv.ui.screens.DevicesScreen
import dev.madusha.sltv.ui.screens.DiagnosticsScreen
import dev.madusha.sltv.ui.screens.HiddenChannelsScreen
import dev.madusha.sltv.ui.screens.HomeScreen
import dev.madusha.sltv.ui.screens.LoginScreen
import dev.madusha.sltv.ui.screens.ParentalScreen
import dev.madusha.sltv.ui.screens.PeoLoginScreen
import dev.madusha.sltv.ui.screens.PlayerScreen
import dev.madusha.sltv.ui.theme.Dimens
import dev.madusha.sltv.ui.theme.FreeTvTheme
import dev.madusha.sltv.ui.theme.LocalAppPalette
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    private val container by lazy { (application as App).container }
    private val appVm: AppViewModel by viewModels {
        viewModelFactory { initializer { AppViewModel(container) } }
    }

    /** True while the activity is the PiP window: the player drops its overlays. */
    private var inPip by mutableStateOf(false)

    /** Latest video aspect (width / height) reported by the player, used for the PiP window shape. */
    private var playerAspect = 16f / 9f

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen() // before super.onCreate
        super.onCreate(savedInstanceState)
        splash.setKeepOnScreenCondition { !appVm.ready } // holds the splash until a route is known (hint, or session when there is none)
        openPlayIntent(intent)
        setContent {
            val settings by container.settings.settings.collectAsStateWithLifecycle(initialValue = UserSettings())
            CompositionLocalProvider(LocalContainer provides container) {
                FreeTvTheme(settings.theme) { AppRoot(appVm, inPip = inPip, onPlayerAspect = ::onPlayerAspect) }
            }
        }
    }

    // Reminders: with the UI showing the in-app banner, the watcher skips the system notification.
    override fun onStart() {
        super.onStart()
        container.reminderWatcher.uiVisible = true
    }

    override fun onStop() {
        container.reminderWatcher.uiVisible = false
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openPlayIntent(intent)
    }

    /**
     * Home while watching shrinks the player into picture-in-picture instead of backgrounding it.
     * Playback keeps running: a PiP activity is paused but still started, so the player's ON_STOP
     * release does not fire, and expanding it back resumes without a re-tune.
     */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (appVm.stack.value.lastOrNull() !is Screen.Player) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || isInPictureInPictureMode) return
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return
        enterPictureInPictureMode(pipParams(playerAspect))
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
    }

    /** The player reports its video aspect; while in PiP, reshape the window to match it. */
    private fun onPlayerAspect(aspect: Float) {
        playerAspect = aspect
        if (isInPictureInPictureMode && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            setPictureInPictureParams(pipParams(aspect))
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun pipParams(aspect: Float): PictureInPictureParams {
        // The system accepts 1/2.39 … 2.39; clamp (rounded to thousandths) so it never rejects the ratio.
        val safe = if (aspect.isFinite() && aspect > 0f) aspect.coerceIn(0.42f, 2.39f) else 16f / 9f
        return PictureInPictureParams.Builder()
            .setAspectRatio(Rational((safe * 1000).roundToInt(), 1000))
            .build()
    }

    private fun openPlayIntent(intent: Intent?) {
        val link = WatchNextMapping.parseDeepLink(intent?.dataString) ?: return
        appVm.openPlayLink(link.channelId, link.catchupStartMs)
    }
}

@Composable
private fun AppRoot(vm: AppViewModel, inPip: Boolean, onPlayerAspect: (Float) -> Unit) {
    val stack by vm.stack.collectAsStateWithLifecycle()
    val palette = LocalAppPalette.current
    val app = LocalContext.current.applicationContext as App
    val screen = stack.lastOrNull() ?: return
    val online by LocalContainerOnline()

    // Programme reminders: one app-wide banner, whatever screen is open (see ReminderWatcher).
    var reminderNotice by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(app) { app.container.reminderWatcher.notices.collect { reminderNotice = it } }

    BackHandler(enabled = stack.size > 1) { vm.pop() }

    Surface(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().background(palette.background)) {
            when (screen) {
                Screen.Login -> LoginScreen(
                    onLoggedIn = { vm.reset(Screen.Home()) },
                    onUsePublicEngine = { app.switchProvider(TvProvider.PEO_PUBLIC) },
                    onUsePeoAccount = { app.switchProvider(TvProvider.PEO_ACCOUNT) },
                )
                Screen.PeoLogin -> PeoLoginScreen(
                    onSignedIn = { vm.reset(Screen.Home()) },
                    onUseFree = { app.switchProvider(TvProvider.PEO_PUBLIC) },
                    onUseDialog = { app.switchProvider(TvProvider.DIALOG) },
                )
                is Screen.Home -> HomeScreen(
                    tab = screen.tab,
                    onTabChange = vm::setTab,
                    onChannelSelected = { vm.push(Screen.Player(it.id)) },
                    onCatchup = { ch, startMs -> vm.push(Screen.Player(ch.id, startMs)) },
                    onOpenDiagnostics = { vm.push(Screen.Diagnostics) },
                    onOpenHidden = { vm.push(Screen.HiddenChannels) },
                    onOpenParental = { vm.push(Screen.Parental) },
                    onOpenDevices = { vm.push(Screen.Devices) },
                    onSignedOut = { vm.reset(Screen.Login) },
                    onPeoSignedOut = { vm.reset(Screen.PeoLogin) },
                )
                is Screen.Player -> PlayerScreen(
                    channelId = screen.channelId,
                    catchupStartMs = screen.catchupStartMs,
                    inPip = inPip,
                    onAspect = onPlayerAspect,
                    onExit = vm::pop,
                )
                Screen.Diagnostics -> DiagnosticsScreen()
                Screen.HiddenChannels -> HiddenChannelsScreen()
                Screen.Devices -> DevicesScreen()
                // Guest source has no account: after "Forgot PIN" go home, not to the Dialog login.
                Screen.Parental -> ParentalScreen(onSignedOut = { vm.reset(if (app.container.provider.hasAccount) Screen.Login else Screen.Home()) })
            }
            if (!online && screen !is Screen.Player) OfflineBanner(Modifier.align(Alignment.TopCenter))
            ToastHost(
                message = reminderNotice,
                onTimeout = { reminderNotice = null },
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = Dimens.SafeV + 8.dp),
            )
        }
    }
}

@Composable
private fun LocalContainerOnline() =
    dev.madusha.sltv.ui.LocalContainer.current.connectivity.online.collectAsStateWithLifecycle(initialValue = true)
