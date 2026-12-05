package dev.jdtech.jellyfin.api

import android.content.Context
import java.io.File
import java.util.concurrent.TimeUnit
import okhttp3.Cache
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient

/**
 * Process-wide OkHttp client shared by every Jellyfin API client (the app singleton, the
 * playback clients and the background workers).
 *
 * Sharing one base client means a single connection pool, a single DNS cache and one HTTP disk
 * cache, so a worker run no longer pays a fresh DNS + TLS handshake and repeat reads can be
 * served from the 32 MB disk cache. Per-request timeouts are still applied by the Jellyfin SDK,
 * which derives its clients from this base via `OkHttpClient.newBuilder()`.
 */
object SharedHttpClient {
    private const val CACHE_DIRECTORY = "http"
    private const val CACHE_SIZE_BYTES = 32L * 1024 * 1024
    private const val MAX_IDLE_CONNECTIONS = 10
    private const val KEEP_ALIVE_MINUTES = 5L

    @Volatile private var instance: OkHttpClient? = null

    fun get(context: Context): OkHttpClient =
        instance
            ?: synchronized(this) {
                instance ?: build(context.applicationContext).also { instance = it }
            }

    private fun build(context: Context): OkHttpClient =
        OkHttpClient.Builder()
            .cache(Cache(File(context.cacheDir, CACHE_DIRECTORY), CACHE_SIZE_BYTES))
            .connectionPool(
                ConnectionPool(MAX_IDLE_CONNECTIONS, KEEP_ALIVE_MINUTES, TimeUnit.MINUTES)
            )
            .build()
}
