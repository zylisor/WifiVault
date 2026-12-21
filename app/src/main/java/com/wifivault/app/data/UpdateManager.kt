package com.wifivault.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.wifivault.app.core.AppUpdate
import com.wifivault.app.core.AppVersion
import com.wifivault.app.core.UpdateInfo
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Checks GitHub for a newer Wi-Fi Vault build and downloads its APK file. This is the only part of
 * the app that uses the internet, and it runs only at app start or when the user asks for it.
 * Installing the downloaded APK is done by Android's own installer.
 *
 * The release tagged "latest" of the GitHub repository holds a small version.json
 * ("versionName" and "versionCode") and the APK app-debug.apk. Both are read through the fixed
 * release download links, so no GitHub account or API token is needed and no API rate limit applies.
 * The repository must be public for these links to work.
 */
object UpdateManager {
    const val REPO = "zylisor/WifiVault"
    const val VERSION_FILE = "version.json"
    const val APK_NAME = "app-debug.apk"
    const val VERSION_URL = "https://github.com/$REPO/releases/latest/download/$VERSION_FILE"
    const val APK_URL = "https://github.com/$REPO/releases/latest/download/$APK_NAME"
    const val UPDATE_DIR = "update"
    private const val UPDATE_PREFIX = "WifiVault-update-"
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 20_000

    /** The version file is a few dozen bytes; never read more than this from GitHub. */
    private const val MAX_VERSION_CHARS = 16_384

    /** A safety cap for the update download (the real APK is about 62 MB). */
    private const val MAX_APK_BYTES = 300L * 1024 * 1024
    private const val TOO_LARGE_MESSAGE = "The update file on GitHub is too large."

    const val OFFLINE_MESSAGE =
        "Could not reach GitHub. Check the internet connection and try again."
    const val NOT_PUBLIC_MESSAGE =
        "No update file was found on GitHub. The Wi-Fi Vault repository must be public and have a build."

    /** What one check found. [Done.info] is null when GitHub has no newer build for the app. */
    sealed class CheckResult {
        data class Done(val info: UpdateInfo?, val message: String) : CheckResult()
        data class Failed(val message: String) : CheckResult()
    }

    /**
     * Reads the version.json file of the release: {"versionName":"2.1","versionCode":12}.
     * Returns null when the text is not a valid version file.
     */
    fun parseVersionFile(json: String): AppVersion? {
        return try {
            val o = JSONObject(json)
            val name = o.optString("versionName", "").trim()
            val code = o.optInt("versionCode", 0)
            if (name.isEmpty() || code <= 0) null else AppVersion(name, code)
        } catch (e: Exception) {
            null
        }
    }

    /** Asks GitHub for the version file of the latest release and compares it with [current]. Blocking. */
    fun check(current: AppVersion): CheckResult {
        val (code, text) = try {
            httpGet(VERSION_URL)
        } catch (e: Exception) {
            return CheckResult.Failed(OFFLINE_MESSAGE)
        }
        if (code == 404) return CheckResult.Failed(NOT_PUBLIC_MESSAGE)
        if (code == 403 || code == 429) {
            return CheckResult.Failed("GitHub did not answer now. Try again later.")
        }
        if (code !in 200..299) return CheckResult.Failed("GitHub did not answer (code $code). Try again later.")
        val remote = parseVersionFile(text)
            ?: return CheckResult.Failed("GitHub sent an update file the app could not read. Try again later.")
        if (!AppUpdate.isNewer(remote, current)) {
            return CheckResult.Done(null, "You have the newest version (${current.versionName}).")
        }
        return CheckResult.Done(
            UpdateInfo(remote.versionName, remote.versionCode, APK_URL),
            "New version ${remote.versionName} is available."
        )
    }

    /** The update APK already downloaded for [versionCode], or null when it is not there or not valid. */
    fun downloadedApk(context: Context, versionCode: Int): File? {
        val f = updateFile(context, versionCode)
        return if (looksLikeApk(f)) f else null
    }

    private fun updateFile(context: Context, versionCode: Int): File =
        File(File(context.cacheDir, UPDATE_DIR), "$UPDATE_PREFIX$versionCode.apk")

    /**
     * Downloads the APK at [url] into the app's cache folder for [versionCode]. [onProgress] gets 0..100.
     * Returns the file and "" on success, or null and a message that says what went wrong.
     */
    fun downloadApk(
        context: Context,
        url: String,
        versionCode: Int,
        onProgress: (Int) -> Unit
    ): Pair<File?, String> {
        val dir = File(context.cacheDir, UPDATE_DIR).apply { mkdirs() }
        val target = updateFile(context, versionCode)
        val part = File(dir, target.name + ".part")
        return try {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = CONNECT_TIMEOUT_MS
            c.readTimeout = READ_TIMEOUT_MS
            c.instanceFollowRedirects = true
            c.setRequestProperty("User-Agent", "WifiVault")
            try {
                val code = c.responseCode
                if (code == 404) return Pair(null, NOT_PUBLIC_MESSAGE)
                if (code !in 200..299) {
                    return Pair(null, "The download failed (code $code). Try again.")
                }
                val total = c.contentLengthLong
                if (total > MAX_APK_BYTES) {
                    part.delete()
                    return Pair(null, TOO_LARGE_MESSAGE)
                }
                var tooBig = false
                c.inputStream.use { input ->
                    part.outputStream().use { output ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        var lastPct = -1
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            done += n
                            if (done > MAX_APK_BYTES) {
                                tooBig = true
                                break
                            }
                            output.write(buf, 0, n)
                            if (total > 0) {
                                val pct = ((done * 100) / total).toInt().coerceIn(0, 100)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    onProgress(pct)
                                }
                            }
                        }
                    }
                }
                if (tooBig) {
                    part.delete()
                    return Pair(null, TOO_LARGE_MESSAGE)
                }
            } finally {
                c.disconnect()
            }
            if (!looksLikeApk(part)) {
                part.delete()
                return Pair(null, "The downloaded file is not a valid APK. Try again.")
            }
            // Keep only this version's file in the cache folder (never the .part file being renamed).
            dir.listFiles()?.forEach { if (it.name != target.name && it.name != part.name) it.delete() }
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) {
                part.delete()
                return Pair(null, "Could not save the update file.")
            }
            Pair(target, "")
        } catch (e: Exception) {
            part.delete()
            Pair(null, "Could not download the update. Check the internet connection and try again.")
        }
    }

    /** An APK is a zip file: it is big enough and starts with "PK". */
    fun looksLikeApk(file: File): Boolean {
        if (!file.exists() || file.length() < 1024) return false
        return try {
            val b = ByteArray(2)
            file.inputStream().use { it.read(b) }
            b[0] == 'P'.code.toByte() && b[1] == 'K'.code.toByte()
        } catch (e: Exception) {
            false
        }
    }

    /** True when Android lets this app open its installer (the user allowed installs from the app). */
    fun canInstall(context: Context): Boolean {
        return try {
            Build.VERSION.SDK_INT >= 26 && context.packageManager.canRequestPackageInstalls()
        } catch (e: Exception) {
            false
        }
    }

    /** Opens Android's installer for the downloaded [apk]. */
    fun installIntent(context: Context, apk: File): Intent {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", apk)
        val intent = Intent(Intent.ACTION_VIEW)
        intent.setDataAndType(uri, "application/vnd.android.package-archive")
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        return intent
    }

    /** Opens the Android settings page where the user allows installs from this app. */
    fun unknownSourcesIntent(context: Context): Intent {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:" + context.packageName)
        )
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return intent
    }

    /** The version of the app on the phone, as Android's package info has it. */
    fun currentVersion(context: Context): AppVersion {
        return try {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            val code = if (Build.VERSION.SDK_INT >= 28) {
                info.longVersionCode.toInt()
            } else {
                @Suppress("DEPRECATION")
                info.versionCode
            }
            AppVersion(info.versionName ?: "0", code)
        } catch (e: Exception) {
            AppVersion("0", 0)
        }
    }

    private fun httpGet(url: String): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = CONNECT_TIMEOUT_MS
        c.readTimeout = READ_TIMEOUT_MS
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", "WifiVault")
        try {
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            // The version file is tiny; read at most MAX_VERSION_CHARS so a bad answer cannot fill memory.
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { reader ->
                val sb = StringBuilder()
                val buf = CharArray(4096)
                while (sb.length < MAX_VERSION_CHARS) {
                    val n = reader.read(buf, 0, minOf(buf.size, MAX_VERSION_CHARS - sb.length))
                    if (n < 0) break
                    sb.append(buf, 0, n)
                }
                sb.toString()
            } ?: ""
            return Pair(code, text)
        } finally {
            c.disconnect()
        }
    }
}
