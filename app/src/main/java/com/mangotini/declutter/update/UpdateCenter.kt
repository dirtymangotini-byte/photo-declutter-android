package com.mangotini.declutter.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.mangotini.declutter.BuildConfig
import com.mangotini.declutter.data.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * The only network user in the app. It reads public releases from this repo's GitHub
 * page and downloads an APK that the user explicitly asks to install.
 */
class UpdateCenter(
    private val context: Context,
    private val settings: SettingsRepository,
    private val now: () -> Long = { System.currentTimeMillis() },
) {
    private val _available = MutableStateFlow<AvailableUpdate?>(null)
    val available: StateFlow<AvailableUpdate?> = _available

    fun dismiss() {
        _available.value = null
    }

    /** Quiet daily check when the app opens. Errors never reach the UI. */
    suspend fun maybeCheckDaily() {
        val current = settings.settings.first()
        val time = now()
        if (!UpdateSchedule.shouldRunQuietCheck(current.lastUpdateCheckAt, time)) return
        runCheck(quiet = true, time = time)
    }

    /** Manual check from About. The caller shows the result. */
    suspend fun checkNow(): CheckOutcome {
        val outcome = runCheck(quiet = false, time = now())
        return if (outcome is CheckOutcome.Found) {
            // Keep the dialog for quiet checks; manual checks also show it.
            outcome
        } else outcome
    }

    private suspend fun runCheck(quiet: Boolean, time: Long): CheckOutcome {
        runCatching { settings.setLastUpdateCheckAt(time) }
        return try {
            val json = httpGetText(RELEASES_URL)
            val update = ReleaseParser.newestUpdate(json, BuildConfig.VERSION_CODE)
            if (update != null) {
                _available.value = update
                CheckOutcome.Found(update)
            } else {
                CheckOutcome.UpToDate
            }
        } catch (_: Exception) {
            if (quiet) CheckOutcome.Failed("") else CheckOutcome.Failed(
                "Could not check for updates right now. Check your internet connection and try again.",
            )
        }
    }

    suspend fun downloadApk(
        update: AvailableUpdate,
        onProgress: (downloaded: Long, total: Long) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val target = File(dir, "photo-declutter-build-${update.buildNumber}.apk")
        val temp = File(dir, target.name + ".part")
        val connection = openConnection(update.apkUrl)
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw IOException("Download failed ($code)")
            val total = connection.contentLengthLong
            var downloaded = 0L
            connection.inputStream.use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        onProgress(downloaded, total)
                    }
                }
            }
            update.checksumUrl?.let { checksumUrl ->
                val expected = ReleaseParser.parseChecksum(httpGetText(checksumUrl))
                    ?: throw IOException("The update checksum is not valid")
                val actual = sha256(temp)
                if (!expected.equals(actual, ignoreCase = true)) {
                    throw IOException("The update file did not match its fingerprint")
                }
            }
            if (temp.length() <= 0L) throw IOException("The update file is empty")
            if (target.exists()) target.delete()
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
            verifyApk(target, update)
            target
        } catch (error: Exception) {
            temp.delete()
            throw error
        } finally {
            connection.disconnect()
        }
    }

    private fun verifyApk(file: File, update: AvailableUpdate) {
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageArchiveInfo(file.absolutePath, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageArchiveInfo(file.absolutePath, 0)
        } ?: throw IOException("The downloaded file is not an app")
        if (info.packageName != BuildConfig.APPLICATION_ID) {
            throw IOException("The update is for a different app")
        }
        val build = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
        if (build != update.buildNumber.toLong()) {
            throw IOException("The update build number does not match")
        }
    }

    private fun openConnection(url: String): HttpURLConnection {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 20_000
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("Accept", "application/octet-stream, application/vnd.github+json")
        connection.setRequestProperty("User-Agent", "PhotoDeclutter/${BuildConfig.VERSION_NAME}")
        return connection
    }

    private fun httpGetText(url: String, maxBytes: Int = 2_000_000): String {
        val connection = openConnection(url)
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw IOException("Request failed ($code)")
            val text = connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                val builder = StringBuilder()
                val buffer = CharArray(8 * 1024)
                while (true) {
                    val read = reader.read(buffer)
                    if (read < 0) break
                    builder.append(buffer, 0, read)
                    if (builder.length > maxBytes) throw IOException("Response is too large")
                }
                builder.toString()
            }
            return text
        } finally {
            connection.disconnect()
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val DAY_MS = UpdateSchedule.DAY_MS
        const val REPO = "dirtymangotini-byte/photo-declutter-android"
        const val RELEASES_URL = "https://api.github.com/repos/$REPO/releases?per_page=30"
    }
}

object ApkInstaller {
    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    fun openInstallPermissionSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }

    /** Returns true if the system installer opened; false if install permission is missing. */
    fun install(context: Context, apk: File): Boolean {
        if (!canInstall(context)) {
            openInstallPermissionSettings(context)
            return false
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        return true
    }
}
