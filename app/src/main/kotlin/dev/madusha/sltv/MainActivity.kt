package dev.madusha.sltv

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.tv.material3.Surface
import dev.madusha.sltv.core.provider.TvProvider
import dev.madusha.sltv.core.provider.WatchNextMapping
import dev.madusha.sltv.ui.LocalContainer
import dev.madusha.sltv.ui.components.OfflineBanner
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
import dev.madusha.sltv.ui.theme.FreeTvTheme

class MainActivity : ComponentActivity() {
    private val container by lazy { (application as App).container }
    private val appVm: AppViewModel by viewModels {
        viewModelFactory { initializer { AppViewModel(container) } }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen() // before super.onCreate
        super.onCreate(savedInstanceState)
        splash.setKeepOnScreenCondition { !appVm.ready } // holds the splash until a route is known (hint, or session when there is none)
        openPlayIntent(intent)
        setContent {
            CompositionLocalProvider(LocalContainer provides container) {
                FreeTvTheme { AppRoot(appVm) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openPlayIntent(intent)
    }

    private fun openPlayIntent(intent: Intent?) {
        val link = WatchNextMapping.parseDeepLink(intent?.dataString) ?: return
        appVm.openPlayLink(link.channelId, link.catchupStartMs)
    }
}

@Composable
private fun AppRoot(vm: AppViewModel) {
    val stack by vm.stack.collectAsStateWithLifecycle()
    val app = LocalContext.current.applicationContext as App
    val screen = stack.lastOrNull() ?: return
    val online by LocalContainerOnline()

    BackHandler(enabled = stack.size > 1) { vm.pop() }

    Surface(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(androidx.compose.ui.graphics.Color(0xFF0E1626), androidx.compose.ui.graphics.Color(0xFF080C14))))) {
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
                is Screen.Player -> PlayerScreen(channelId = screen.channelId, catchupStartMs = screen.catchupStartMs, onExit = vm::pop)
                Screen.Diagnostics -> DiagnosticsScreen()
                Screen.HiddenChannels -> HiddenChannelsScreen()
                Screen.Devices -> DevicesScreen()
                // Guest source has no account: after "Forgot PIN" go home, not to the Dialog login.
                Screen.Parental -> ParentalScreen(onSignedOut = { vm.reset(if (app.container.provider.hasAccount) Screen.Login else Screen.Home()) })
            }
            if (!online && screen !is Screen.Player) OfflineBanner(Modifier.align(Alignment.TopCenter))
        }
    }
}

@Composable
private fun LocalContainerOnline() =
    dev.madusha.sltv.ui.LocalContainer.current.connectivity.online.collectAsStateWithLifecycle(initialValue = true)
