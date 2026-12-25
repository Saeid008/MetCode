package com.metcode

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

enum class StationCatalogUpdateStatus {
    UPDATED,
    UNCHANGED,
    FAILED
}

data class StationCatalogUpdateResult(
    val status: StationCatalogUpdateStatus,
    val stationCount: Int,
    val timestampMillis: Long
)

/**
 * Downloads the public StationData.kt source, extracts only its documented RAW table,
 * validates every record, and persists the new catalog for offline use.
 */
class StationCatalogUpdater(context: Context) {

    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(
        StationData.CACHE_PREFERENCES,
        Context.MODE_PRIVATE
    )

    fun lastUpdatedAt(): Long =
        preferences.getLong(StationData.CACHE_LAST_UPDATED_KEY, 0L)

    fun update(onComplete: (StationCatalogUpdateResult) -> Unit) {
        executor.execute {
            // Parse and persist off the UI thread, then publish the new immutable snapshot on the main thread.
            val result = updateBlocking(publishInMemory = false)
            mainHandler.post {
                if (result.status != StationCatalogUpdateStatus.FAILED) {
                    StationData.loadCached(appContext)
                }
                onComplete(result)
            }
        }
    }

    /** Synchronous entry point for WorkManager; call only from a background worker thread. */
    fun updateBlocking(publishInMemory: Boolean = true): StationCatalogUpdateResult =
        synchronized(updateLock) {
            try {
                downloadAndInstall(publishInMemory)
            } catch (_: Exception) {
                StationCatalogUpdateResult(
                    status = StationCatalogUpdateStatus.FAILED,
                    stationCount = StationData.records.size,
                    timestampMillis = lastUpdatedAt()
                )
            }
        }

    private fun downloadAndInstall(publishInMemory: Boolean): StationCatalogUpdateResult {
        var connection: HttpURLConnection? = null
        try {
            val cacheBust = if (StationData.REMOTE_SOURCE_URL.contains("?")) "&" else "?"
            val requestUrl = StationData.REMOTE_SOURCE_URL + cacheBust + "t=" + System.currentTimeMillis()
            connection = (URL(requestUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 20_000
                useCaches = false
                instanceFollowRedirects = true
                setRequestProperty("Accept", "text/plain")
                setRequestProperty("User-Agent", "MetCode-Android")
                setRequestProperty("Cache-Control", "no-cache")
            }
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("Station source returned HTTP " + connection.responseCode)
            }
            if (connection.url.host != "raw.githubusercontent.com") {
                throw IOException("Unexpected station source host.")
            }

            val source = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            if (source.length > MAX_SOURCE_CHARS) throw IOException("Station source exceeds the size limit.")

            // Parse and validate fully before touching the local cache or live station lists.
            val downloaded = StationData.parseRemoteSource(source)
            val changed = downloaded != StationData.records
            val timestamp = System.currentTimeMillis()
            val saved = preferences.edit()
                .putString(StationData.CACHE_ROWS_KEY, StationData.serializeRows(downloaded))
                .putLong(StationData.CACHE_LAST_UPDATED_KEY, timestamp)
                .commit()
            if (!saved) throw IOException("Could not save the updated station catalog.")

            // The live snapshot is updated after persistence for foreground requests. Periodic workers
            // update the offline cache only; the Station settings screen reloads it when opened.
            if (publishInMemory) StationData.replaceCatalog(downloaded)
            return StationCatalogUpdateResult(
                if (changed) StationCatalogUpdateStatus.UPDATED else StationCatalogUpdateStatus.UNCHANGED,
                downloaded.size,
                timestamp
            )
        } finally {
            connection?.disconnect()
        }
    }

    companion object {
        private const val MAX_SOURCE_CHARS = 1_000_000
        private val updateLock = Any()
        private val executor = Executors.newSingleThreadExecutor()
        private val mainHandler = Handler(Looper.getMainLooper())
    }
}
