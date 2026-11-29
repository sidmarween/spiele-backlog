package de.marween.spielebacklog

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Eigener Bild-Lader: Manche News-Seiten (z. B. hinter Cloudflare) blocken Bilder,
 * wenn sie nicht von einem „Browser“ abgerufen werden.
 */
class BacklogApp : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        German.init(this)
        Art.init(this)
    }

    override fun newImageLoader(): ImageLoader {
        val client = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val req = chain.request()
                val host = req.url.host
                // Wikimedia möchte eine aussagekräftige App-Kennung, alle anderen bekommen einen Browser
                val ua = if (host.endsWith("wikimedia.org") || host.endsWith("wikipedia.org")) Net.UA else Net.BROWSER_UA
                chain.proceed(
                    req.newBuilder()
                        .header("User-Agent", ua)
                        .header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
                        .build()
                )
            }
            .build()
        return ImageLoader.Builder(this)
            .okHttpClient(client)
            .diskCache { DiskCache.Builder().directory(cacheDir.resolve("bilder")).maxSizeBytes(150L * 1024 * 1024).build() }
            .crossfade(true)
            .respectCacheHeaders(false)
            .build()
    }
}
