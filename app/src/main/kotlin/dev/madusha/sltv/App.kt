package dev.madusha.sltv

import android.app.Application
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
import okio.Path.Companion.toOkioPath
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import dev.madusha.sltv.core.player.DeviceTier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@OptIn(markerClass = [UnstableApi::class])
class App : Application(), SingletonImageLoader.Factory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        if (BuildConfig.DEBUG) {
            StrictMode.setThreadPolicy(StrictMode.ThreadPolicy.Builder().detectAll().penaltyLog().build())
            StrictMode.setVmPolicy(StrictMode.VmPolicy.Builder().detectAll().penaltyLog().build())
        }
        // Loading the Widevine HAL costs 100-300 ms on weak SoCs; pay it in the background at launch
        // so the first channel doesn't. Media3 reuses the already-loaded HAL.
        container.appScope.launch(Dispatchers.IO) {
            runCatching { FrameworkMediaDrm.newInstance(C.WIDEVINE_UUID).release() }
        }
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
