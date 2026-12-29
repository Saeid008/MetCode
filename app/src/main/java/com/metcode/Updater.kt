package com.metcode

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageInfo
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale

/**
 * GitHub Releases updater. The UI owns all text and state; this class reports
 * check/download events and only opens Android's package installer on request.
 */
object Updater {

    @ConsistentCopyVisibility
    data class UpdateInfo internal constructor(
        val tag: String,
        val notes: String,
        internal val apkUrl: String,
        internal val shaUrl: String?
    )

    interface Listener {
        fun onChecking()
        fun onUpToDate(currentVersion: String)
        fun onUpdateAvailable(info: UpdateInfo)
        fun onDownloadStarted()
        fun onDownloadProgress(downloadedBytes: Long, totalBytes: Long)
        fun onDownloadReady(file: File)
        fun onFailure(reason: String)
    }

    enum class InstallResult { STARTED, NEEDS_PERMISSION, FAILED }

    private class Release(
        val tag: String,
        val apkUrl: String?,
        val shaUrl: String?,
        val notes: String
    )

    private class UpdateException(val reason: String) : Exception(reason)

    fun currentVersion(a: Activity): String {
        return AppVersion.get(a).ifEmpty { "0" }
    }

    fun check(a: Activity, listener: Listener) {
        val repo = TextConfig.read(a, "app_config.txt")["update_repo"].orEmpty().trim()
        // This app only accepts releases from its own official repository.
        if (!repo.equals("Saeid008/MetCode", ignoreCase = true)) {
            ui(a) { listener.onFailure("no_repo") }
            return
        }

        ui(a) { listener.onChecking() }
        Thread {
            try {
                val release = latestRelease(repo)
                val current = currentVersion(a)
                if (!newer(release.tag, current)) {
                    ui(a) { listener.onUpToDate(current) }
                } else if (release.apkUrl.isNullOrBlank()) {
                    ui(a) { listener.onFailure("no_apk") }
                } else {
                    val info = UpdateInfo(release.tag, release.notes, release.apkUrl, release.shaUrl)
                    ui(a) { listener.onUpdateAvailable(info) }
                }
            } catch (_: Exception) {
                ui(a) { listener.onFailure("failed") }
            }
        }.start()
    }

    fun download(a: Activity, update: UpdateInfo, listener: Listener) {
        ui(a) { listener.onDownloadStarted() }
        Thread {
            var file: File? = null
            var connection: HttpURLConnection? = null
            try {
                val directory = a.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: a.filesDir
                if (!directory.exists() && !directory.mkdirs()) throw IOException("download directory")
                val outputFile = File(directory, "MetCode-update.apk")
                file = outputFile
                if (outputFile.exists()) outputFile.delete()

                if (!isTrustedReleaseAssetUrl(update.apkUrl)) {
                    throw UpdateException("untrusted_url")
                }
                val downloadConnection = URL(update.apkUrl).openConnection() as HttpURLConnection
                connection = downloadConnection
                downloadConnection.connectTimeout = 15000
                downloadConnection.readTimeout = 30000
                downloadConnection.setRequestProperty("Accept", "application/vnd.android.package-archive")
                downloadConnection.setRequestProperty("User-Agent", "MetCode Android Updater")
                val response = downloadConnection.responseCode
                if (response !in 200..299) throw IOException("HTTP " + response)
                if (!isTrustedFinalAssetUrl(downloadConnection.url)) {
                    throw UpdateException("untrusted_url")
                }

                val total = downloadConnection.contentLength.toLong()
                val digest = MessageDigest.getInstance("SHA-256")
                var downloaded = 0L
                var lastPercent = -1
                downloadConnection.inputStream.use { input ->
                    outputFile.outputStream().buffered().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                            digest.update(buffer, 0, count)
                            downloaded += count
                            val percent = if (total > 0) ((downloaded * 100L) / total).toInt().coerceIn(0, 100) else -1
                            if (percent != lastPercent || downloaded % (256 * 1024L) < count) {
                                lastPercent = percent
                                val currentBytes = downloaded
                                ui(a) { listener.onDownloadProgress(currentBytes, total) }
                            }
                        }
                    }
                }
                downloadConnection.disconnect()
                connection = null

                if (downloaded <= 0L || !outputFile.exists() || outputFile.length() != downloaded) {
                    throw IOException("incomplete download")
                }

                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                // A missing, unreachable, or malformed checksum must stop the update.
                val shaUrl = update.shaUrl ?: throw UpdateException("missing_checksum")
                if (!isTrustedReleaseAssetUrl(shaUrl)) {
                    throw UpdateException("untrusted_url")
                }
                val expected = fetchSha(shaUrl)
                if (!expected.equals(actual, true)) {
                    throw UpdateException("bad_checksum")
                }

                @Suppress("DEPRECATION")
                val archive = a.packageManager.getPackageArchiveInfo(outputFile.absolutePath, 0)
                if (archive == null || archive.packageName != a.packageName) {
                    throw UpdateException("bad_file")
                }

                @Suppress("DEPRECATION")
                val installed = a.packageManager.getPackageInfo(a.packageName, 0)
                if (codeOf(archive) <= codeOf(installed)) {
                    throw UpdateException("same_code")
                }

                val readyFile = outputFile
                ui(a) {
                    listener.onDownloadProgress(downloaded, downloaded)
                    listener.onDownloadReady(readyFile)
                }
            } catch (e: UpdateException) {
                file?.delete()
                ui(a) { listener.onFailure(e.reason) }
            } catch (_: Exception) {
                file?.delete()
                ui(a) { listener.onFailure("failed") }
            } finally {
                connection?.disconnect()
            }
        }.start()
    }

    fun install(a: Activity, file: File): InstallResult {
        if (!file.exists() || file.length() == 0L) return InstallResult.FAILED

        if (Build.VERSION.SDK_INT >= 26 && !a.packageManager.canRequestPackageInstalls()) {
            return try {
                a.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + a.packageName)
                    )
                )
                InstallResult.NEEDS_PERMISSION
            } catch (_: Exception) {
                InstallResult.FAILED
            }
        }

        return try {
            val uri = FileProvider.getUriForFile(a, a.packageName + ".fileprovider", file)
            a.startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            InstallResult.STARTED
        } catch (_: Exception) {
            InstallResult.FAILED
        }
    }

    // ------------------------------------------------------------ release lookup

    private fun latestRelease(repo: String): Release {
        return try {
            fromApi(repo)
        } catch (_: Exception) {
            fromRedirect(repo)
        }
    }

    private fun fromApi(repo: String): Release {
        val json = JSONObject(httpGet("https://api.github.com/repos/" + repo + "/releases/latest"))
        val assets = json.getJSONArray("assets")
        var preferredApk: String? = null
        var fallbackApk: String? = null
        var preferredName: String? = null
        var fallbackName: String? = null
        val shaMap = HashMap<String, String>()

        for (i in 0 until assets.length()) {
            val asset = assets.getJSONObject(i)
            val name = asset.getString("name")
            val url = asset.getString("browser_download_url")
            if (name.endsWith(".apk", true)) {
                if (name.equals("MetCode.apk", true)) {
                    preferredApk = url
                    preferredName = name
                } else if (fallbackApk == null || name.equals("app-release.apk", true)) {
                    fallbackApk = url
                    fallbackName = name
                }
            } else if (name.endsWith(".sha256", true)) {
                shaMap[name.lowercase(Locale.US)] = url
            }
        }

        val selectedApk = preferredApk ?: fallbackApk
        val selectedName = preferredName ?: fallbackName
        val sha = selectedName?.let { shaMap[(it + ".sha256").lowercase(Locale.US)] }
        return Release(
            json.getString("tag_name"),
            selectedApk,
            sha,
            json.optString("body", "")
        )
    }

    private fun fromRedirect(repo: String): Release {
        val connection = URL("https://github.com/" + repo + "/releases/latest").openConnection() as HttpURLConnection
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 15000
        connection.readTimeout = 15000
        try {
            val location = connection.getHeaderField("Location") ?: throw IOException("no release")
            val tag = location.substringAfter("/releases/tag/", "").substringBefore('?').trim('/')
            if (tag.isEmpty()) throw IOException("no release")

            val primary = "https://github.com/" + repo + "/releases/download/" + tag + "/MetCode.apk"
            val fallback = "https://github.com/" + repo + "/releases/download/" + tag + "/app-release.apk"
            val apk = if (existsUrl(primary)) primary else fallback
            return Release(tag, apk, apk + ".sha256", "")
        } finally {
            connection.disconnect()
        }
    }

    private fun existsUrl(url: String): Boolean = try {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.requestMethod = "HEAD"
        connection.instanceFollowRedirects = true
        connection.connectTimeout = 5000
        connection.readTimeout = 5000
        try {
            connection.responseCode in 200..399
        } finally {
            connection.disconnect()
        }
    } catch (_: Exception) {
        false
    }

    private fun fetchSha(url: String): String {
        val content = try {
            httpGet(url)
        } catch (_: Exception) {
            throw UpdateException("checksum_unavailable")
        }
        val match = Regex("""^\s*([0-9a-fA-F]{64})(?:\s+[*]?[^\r\n]+)?\s*$""")
            .matchEntire(content)
            ?: throw UpdateException("bad_checksum_file")
        return match.groupValues[1].lowercase(Locale.US)
    }

    private fun isTrustedReleaseAssetUrl(raw: String): Boolean = try {
        val url = URL(raw)
        url.protocol.equals("https", true) &&
            url.host.equals("github.com", true) &&
            url.path.startsWith("/Saeid008/MetCode/releases/download/")
    } catch (_: Exception) {
        false
    }

    private fun isTrustedFinalAssetUrl(url: URL): Boolean {
        if (!url.protocol.equals("https", true)) return false
        return (url.host.equals("github.com", true) &&
            url.path.startsWith("/Saeid008/MetCode/releases/download/")) ||
            url.host.equals("release-assets.githubusercontent.com", true)
    }

    private fun httpGet(url: String): String {
        val parsed = URL(url)
        val isApi = parsed.protocol.equals("https", true) &&
            parsed.host.equals("api.github.com", true) &&
            parsed.path == "/repos/Saeid008/MetCode/releases/latest"
        if (!isApi && !isTrustedReleaseAssetUrl(url)) {
            throw UpdateException("untrusted_url")
        }
        val connection = parsed.openConnection() as HttpURLConnection
        connection.connectTimeout = 15000
        connection.readTimeout = 15000
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        connection.setRequestProperty("User-Agent", "MetCode Android Updater")
        try {
            if (connection.responseCode !in 200..299) throw IOException("HTTP " + connection.responseCode)
            val finalUrl = connection.url
            val trustedFinal = finalUrl.protocol.equals("https", true) &&
                (finalUrl.host.equals("api.github.com", true) ||
                    finalUrl.host.equals("github.com", true) ||
                    finalUrl.host.equals("release-assets.githubusercontent.com", true))
            if (!trustedFinal) throw UpdateException("untrusted_url")
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    @Suppress("DEPRECATION")
    private fun codeOf(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()

    /** Numeric comparison makes tags such as v0.2.0 newer than the installed 0.1.0. */
    private fun newer(tag: String, current: String): Boolean {
        fun numbers(value: String) = Regex("\\d+").findAll(value).map { it.value.toInt() }.toList()
        val target = numbers(tag)
        val installed = numbers(current)
        for (i in 0 until maxOf(target.size, installed.size)) {
            val left = target.getOrElse(i) { 0 }
            val right = installed.getOrElse(i) { 0 }
            if (left != right) return left > right
        }
        return false
    }

    private fun ui(a: Activity, action: () -> Unit) {
        a.runOnUiThread {
            if (!a.isFinishing && !a.isDestroyed) action()
        }
    }
}
