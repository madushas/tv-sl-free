package dev.madusha.sltv

import android.app.Application
import android.content.Intent
import android.os.StrictMode
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.drm.FrameworkMediaDrm
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import dev.madusha.sltv.core.player.DeviceTier
import dev.madusha.sltv.core.provider.ProviderStore
import dev.madusha.sltv.core.provider.TvProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import okio.Path.Companion.toOkioPath

@OptIn(markerClass = [UnstableApi::class])
class App : Application(), SingletonImageLoader.Factory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this, ProviderStore.get(this))
        container.startPreviewChannels()
        container.startReminders()
        container.startTvInputSync()
        if (BuildConfig.DEBUG) {
            StrictMode.setThreadPolicy(StrictMode.ThreadPolicy.Builder().detectAll().penaltyLog().build())
            StrictMode.setVmPolicy(StrictMode.VmPolicy.Builder().detectAll().penaltyLog().build())
        }
        // Loading the Widevine HAL costs 100-300 ms on weak SoCs; pay it in the background at launch
        // so the first channel doesn't. Media3 reuses the already-loaded HAL.
        if (container.provider.usesWidevine) {
            container.appScope.launch(Dispatchers.IO) {
                runCatching { FrameworkMediaDrm.newInstance(C.WIDEVINE_UUID).release() }
            }
        }
    }

    /**
     * The whole object graph is built for one provider, so switching = persist the choice and restart the process
     * (also drops every in-memory cache of the old backend). Favourites/hidden/PIN are provider-agnostic Room data.
     */
    fun switchProvider(next: TvProvider) {
        if (next == container.provider) return
        ProviderStore.set(this, next)
        val launch = packageManager.getLaunchIntentForPackage(packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK) ?: return
        startActivity(launch)
        Runtime.getRuntime().exit(0)
    }

    // Channel logos share the app's OkHttp pool instead of opening their own.
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { container.imageHttp })) }
            // Logos are tiny; a small RAM cache is plenty and keeps 2 GB sticks out of GC trouble.
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, if (DeviceTier.of(context) == DeviceTier.LOW) 0.04 else 0.08)
                    .build()
            }
            // §7.3: 100 MB disk cache; the interceptor marks /global/images/* immutable (30 d) so Coil keeps them.
            .diskCache {
                DiskCache.Builder()
                    .directory(context.cacheDir.resolve("img").toOkioPath())
                    .maxSizeBytes(100L * 1024 * 1024)
                    .build()
            }
            .build()
}
