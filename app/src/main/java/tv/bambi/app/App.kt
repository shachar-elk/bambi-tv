package tv.bambi.app

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.SvgDecoder

class App : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        Lang.load(this)
        Store(this).prepare()
        registerActivityLifecycleCallbacks(Access)
        registerActivityLifecycleCallbacks(Reminders)
    }

    override fun newImageLoader() = ImageLoader.Builder(this)
        .components { add(SvgDecoder.Factory()) }
        .crossfade(true)
        .respectCacheHeaders(false) // logos rarely change; keep them on disk
        .build()
}
