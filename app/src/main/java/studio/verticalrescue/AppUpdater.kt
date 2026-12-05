package studio.verticalrescue

import android.app.PendingIntent
import android.content.*
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings as SystemSettings
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * End-to-end In-App OTA Self-Updater for GitHub Releases:
 *  1. Queries final (non-draft, non-prerelease) releases on GitHub and compares Semantic Versions.
 *  2. Atomically downloads the release APK with live progress reporting & byte-size validation.
 *  3. Pre-validates archive packageName, versionCode, targetSdk, and SHA-256 signing certificate.
 *  4. Installs seamlessly in-place via Android's PackageInstaller.Session API (preserving settings).
 *  5. If a signature/downgrade conflict ever exists, exports the verified new APK into public
 *     Downloads/ FIRST (so uninstalling the old app never deletes the new APK!) and guides clean
 *     old-app removal + installation.
 *  6. Automatically purges stale temporary APK caches after a successful upgrade.
 */
internal object AppUpdater {
    const val GITHUB_REPO = "solerunner26/Spidey4Google"
    private const val RELEASES_API = "https://api.github.com/repos/$GITHUB_REPO/releases"

    data class SemVer(val major: Int, val minor: Int, val patch: Int) : Comparable<SemVer> {
        override fun compareTo(other: SemVer): Int {
            if (major != other.major) return major.compareTo(other.major)
            if (minor != other.minor) return minor.compareTo(other.minor)
            return patch.compareTo(other.patch)
        }
        override fun toString(): String = "$major.$minor.$patch"
    }

    data class ReleaseInfo(
        val tagName: String,
        val version: SemVer,
        val title: String,
        val notes: String,
        val apkName: String,
        val apkUrl: String,
        val apkSizeBytes: Long
    )

    sealed class Status {
        data object Idle : Status()
        data object Checking : Status()
        data class UpToDate(val currentVersion: String) : Status()
        data class Available(val release: ReleaseInfo, val currentVersion: String) : Status()
        data class Downloading(val release: ReleaseInfo, val percent: Int, val downloadedMb: Float, val totalMb: Float) : Status()
        data class ReadyToInstall(val release: ReleaseInfo, val apkFile: File) : Status()
        data class NeedsPermission(val release: ReleaseInfo, val apkFile: File) : Status()
        data class NeedsCleanReinstall(val release: ReleaseInfo, val savedPublicName: String, val reason: String) : Status()
        data class Installing(val release: ReleaseInfo) : Status()
        data class Error(val message: String, val retryRelease: ReleaseInfo? = null) : Status()
    }

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val busy = AtomicBoolean(false)
    private var lastAutoCheckMs = 0L

    @Volatile
    var status: Status = Status.Idle
        private set

    private var listener: ((Status) -> Unit)? = null

    fun attachListener(l: ((Status) -> Unit)?) {
        listener = l
        l?.invoke(status)
    }

    private fun publish(next: Status) {
        status = next
        mainHandler.post { listener?.invoke(next) }
    }

    /** Parses final semantic version tags such as "v3.1.0" or "3.2". Rejects beta/rc/alpha tags. */
    fun parseFinalVersion(raw: String): SemVer? {
        val trimmed = raw.trim().removePrefix("v").removePrefix("V")
        if (trimmed.isEmpty() || trimmed.contains('-')) return null // Ignore pre-releases like 2.0-beta
        val parts = trimmed.split('.')
        if (parts.size !in 2..3) return null
        val major = parts[0].toIntOrNull() ?: return null
        val minor = parts[1].toIntOrNull() ?: return null
        val patch = if (parts.size == 3) (parts[2].toIntOrNull() ?: return null) else 0
        if (major < 0 || minor < 0 || patch < 0) return null
        return SemVer(major, minor, patch)
    }

    /** Parses GitHub /releases JSON array and selects the highest final release containing a valid APK asset. */
    fun parseLatestFinalRelease(jsonArrayText: String): ReleaseInfo? {
        val arr = JSONArray(jsonArrayText)
        var best: ReleaseInfo? = null
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            if (obj.optBoolean("draft", false) || obj.optBoolean("prerelease", false)) continue
            val tag = obj.optString("tag_name", "")
            val ver = parseFinalVersion(tag) ?: continue
            val assets = obj.optJSONArray("assets") ?: continue

            var chosenAsset: JSONObject? = null
            for (j in 0 until assets.length()) {
                val a = assets.optJSONObject(j) ?: continue
                val name = a.optString("name", "")
                val url = a.optString("browser_download_url", "")
                val size = a.optLong("size", 0L)
                if (!name.endsWith(".apk", ignoreCase = true) || url.isBlank() || size < 100_000L) continue
                // Prefer final *-release.apk asset over legacy debug names
                if (chosenAsset == null || name.contains("release", ignoreCase = true)) {
                    chosenAsset = a
                }
            }
            if (chosenAsset != null && (best == null || ver > best.version)) {
                best = ReleaseInfo(
                    tagName = tag,
                    version = ver,
                    title = obj.optString("name", tag).ifBlank { "Vertical Rescue $ver" },
                    notes = obj.optString("body", "").trim(),
                    apkName = chosenAsset.optString("name", "VerticalRescue-$ver-release.apk"),
                    apkUrl = chosenAsset.optString("browser_download_url"),
                    apkSizeBytes = chosenAsset.optLong("size", 0L)
                )
            }
        }
        return best
    }

    fun installedVersionName(context: Context): String = try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "3.1.0"
    } catch (_: Throwable) {
        "3.1.0"
    }

    fun installedSemVer(context: Context): SemVer =
        parseFinalVersion(installedVersionName(context)) ?: SemVer(3, 1, 0)

    /** Purges old cached update APKs once the newly installed version is running. */
    fun cleanupOldFiles(context: Context) {
        executor.execute {
            try {
                val prefs = Settings.of(context)
                val currentCode = context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode
                val lastCleanedCode = prefs.getLong("last_cleaned_version_code", -1L)
                val dir = File(context.cacheDir, "updates")
                if (currentCode != lastCleanedCode && dir.exists()) {
                    dir.listFiles()?.forEach { it.delete() }
                    prefs.edit().putLong("last_cleaned_version_code", currentCode).apply()
                } else if (dir.exists()) {
                    // Always remove partial .part files older than 30 minutes
                    val cutoff = System.currentTimeMillis() - 30 * 60_000L
                    dir.listFiles()?.filter { it.name.endsWith(".part") && it.lastModified() < cutoff }?.forEach { it.delete() }
                }
            } catch (_: Throwable) {}
        }
    }

    /** Checks GitHub Releases (auto-check throttled to once per 20 minutes; manual check always runs). */
    fun checkForUpdates(context: Context, manual: Boolean) {
        val now = System.currentTimeMillis()
        if (!manual && (now - lastAutoCheckMs < 20 * 60_000L || status is Status.Available || status is Status.Downloading)) {
            return
        }
        if (!busy.compareAndSet(false, true)) return
        lastAutoCheckMs = now
        val appContext = context.applicationContext
        if (manual) publish(Status.Checking)

        executor.execute {
            try {
                val conn = (URL("$RELEASES_API?per_page=10").openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 10_000
                    readTimeout = 12_000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "VerticalRescue-Android-Updater")
                }
                val code = conn.responseCode
                if (code != HttpURLConnection.HTTP_OK) {
                    if (manual) publish(Status.Error("GitHub check returned HTTP $code. Try again shortly."))
                    else publish(Status.Idle)
                    return@execute
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val latest = parseLatestFinalRelease(body)
                val currentVer = installedSemVer(appContext)
                val currentStr = installedVersionName(appContext)

                if (latest != null && latest.version > currentVer) {
                    publish(Status.Available(latest, currentStr))
                } else {
                    if (manual) publish(Status.UpToDate(currentStr))
                    else if (status is Status.Checking) publish(Status.Idle)
                }
            } catch (e: Throwable) {
                if (manual) publish(Status.Error("Could not reach GitHub (${e.javaClass.simpleName}). Check internet connection."))
                else if (status is Status.Checking) publish(Status.Idle)
            } finally {
                busy.set(false)
            }
        }
    }

    /** Downloads the release APK atomically, verifies integrity & certificates, and triggers installation. */
    fun downloadAndInstall(context: Context, release: ReleaseInfo) {
        if (!busy.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        publish(Status.Downloading(release, 0, 0f, release.apkSizeBytes / 1_048_576f))

        executor.execute {
            val dir = File(appContext.cacheDir, "updates").apply { mkdirs() }
            val partFile = File(dir, "${release.apkName}.part")
            val finalFile = File(dir, release.apkName)
            try {
                if (finalFile.exists() && finalFile.length() == release.apkSizeBytes) {
                    busy.set(false)
                    proceedWithVerifiedApk(appContext, release, finalFile)
                    return@execute
                }
                partFile.delete()
                var currentUrl = release.apkUrl
                var redirects = 0
                var conn: HttpURLConnection
                while (true) {
                    conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                        instanceFollowRedirects = true
                        connectTimeout = 15_000
                        readTimeout = 30_000
                        setRequestProperty("User-Agent", "VerticalRescue-Android-Updater")
                    }
                    val code = conn.responseCode
                    if (code in 301..308) {
                        val loc = conn.getHeaderField("Location") ?: break
                        currentUrl = loc
                        if (++redirects > 6) throw IllegalStateException("Too many redirects")
                        continue
                    }
                    if (code != HttpURLConnection.HTTP_OK) {
                        throw IllegalStateException("Download failed with HTTP $code")
                    }
                    break
                }

                val expected = conn.contentLengthLong.takeIf { it > 0L } ?: release.apkSizeBytes
                val totalMb = expected / 1_048_576f
                var downloaded = 0L
                var lastPct = -1

                conn.inputStream.use { input ->
                    FileOutputStream(partFile).use { output ->
                        val buf = ByteArray(32 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            output.write(buf, 0, n)
                            downloaded += n
                            val pct = if (expected > 0L) ((downloaded * 100L) / expected).toInt().coerceIn(0, 99) else 50
                            if (pct != lastPct) {
                                lastPct = pct
                                publish(Status.Downloading(release, pct, downloaded / 1_048_576f, totalMb))
                            }
                        }
                        output.fd.sync()
                    }
                }

                if (release.apkSizeBytes > 0L && downloaded != release.apkSizeBytes) {
                    partFile.delete()
                    throw IllegalStateException("Incomplete download ($downloaded / ${release.apkSizeBytes} bytes)")
                }

                finalFile.delete()
                if (!partFile.renameTo(finalFile)) {
                    partFile.copyTo(finalFile, overwrite = true)
                    partFile.delete()
                }

                busy.set(false)
                proceedWithVerifiedApk(appContext, release, finalFile)
            } catch (e: Throwable) {
                partFile.delete()
                busy.set(false)
                publish(Status.Error("Update download failed: ${e.message ?: e.javaClass.simpleName}", release))
            }
        }
    }

    /** Resume install after returning from Android's 'Install unknown apps' settings screen. */
    fun resumePendingIfPermitted(context: Context) {
        val st = status
        if (st is Status.NeedsPermission && context.packageManager.canRequestPackageInstalls()) {
            proceedWithVerifiedApk(context.applicationContext, st.release, st.apkFile)
        }
    }

    private fun sha256CertOf(pkg: PackageInfo?): String? {
        val sig = pkg?.signingInfo?.apkContentsSigners?.firstOrNull()
            ?: pkg?.signingInfo?.signingCertificateHistory?.firstOrNull()
            ?: return null
        return MessageDigest.getInstance("SHA-256").digest(sig.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }

    private fun proceedWithVerifiedApk(context: Context, release: ReleaseInfo, apkFile: File) {
        val pm = context.packageManager
        val flags = PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
        val archiveInfo = pm.getPackageArchiveInfo(apkFile.absolutePath, flags)
        if (archiveInfo == null || archiveInfo.packageName != context.packageName) {
            apkFile.delete()
            publish(Status.Error("Downloaded APK is invalid or corrupted.", release))
            return
        }

        val installedInfo = try { pm.getPackageInfo(context.packageName, flags) } catch (_: Throwable) { null }
        val installedCert = sha256CertOf(installedInfo)
        val archiveCert = sha256CertOf(archiveInfo)
        val installedTarget = installedInfo?.applicationInfo?.targetSdkVersion ?: 0
        val archiveTarget = archiveInfo.applicationInfo?.targetSdkVersion ?: 0

        // Pre-detect any incompatible old installation BEFORE PackageInstaller fails!
        if (installedInfo != null) {
            val certConflict = installedCert != null && archiveCert != null && installedCert != archiveCert
            val sdkDowngrade = archiveTarget in 1 until installedTarget
            val codeDowngrade = archiveInfo.longVersionCode < installedInfo.longVersionCode
            if (certConflict || sdkDowngrade || codeDowngrade) {
                val savedName = exportToPublicDownloads(context, apkFile, release)
                val reason = when {
                    certConflict -> "Your currently installed build was signed with a different key."
                    sdkDowngrade -> "Your currently installed build targets a newer preview SDK."
                    else -> "Your currently installed build has a higher test version code."
                }
                publish(Status.NeedsCleanReinstall(release, savedName, reason))
                return
            }
        }

        if (!pm.canRequestPackageInstalls()) {
            publish(Status.NeedsPermission(release, apkFile))
            return
        }

        commitPackageInstallerSession(context, release, apkFile)
    }

    fun openInstallPermissionSettings(context: Context) {
        val intent = Intent(
            SystemSettings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    /** Launches Android's native uninstall confirmation for the conflicting old app after saving new APK in Downloads. */
    fun promptOldAppUninstall(context: Context) {
        val intent = Intent(Intent.ACTION_DELETE, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    /** Exports verified APK to public Downloads/ so it survives old-app uninstallation untouched. */
    private fun exportToPublicDownloads(context: Context, apkFile: File, release: ReleaseInfo): String {
        val displayName = "VerticalRescue-${release.version}-Pixel10Pro-release.apk"
        return try {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, displayName)
                put(MediaStore.Downloads.MIME_TYPE, "application/vnd.android.package-archive")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(apkFile).use { input -> input.copyTo(out) }
                }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            displayName
        } catch (_: Throwable) {
            displayName
        }
    }

    private fun commitPackageInstallerSession(context: Context, release: ReleaseInfo, apkFile: File) {
        try {
            publish(Status.Installing(release))
            val installer = context.packageManager.packageInstaller
            // Abandon any stale unclosed sessions owned by our app
            installer.mySessions.forEach { info ->
                if (!info.isActive) try { installer.abandonSession(info.sessionId) } catch (_: Throwable) {}
            }
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(context.packageName)
                setSize(apkFile.length())
            }
            val sessionId = installer.createSession(params)
            installer.openSession(sessionId).use { session ->
                session.openWrite("base.apk", 0, apkFile.length()).use { out ->
                    FileInputStream(apkFile).use { input -> input.copyTo(out) }
                    session.fsync(out)
                }
                val callbackIntent = Intent(context, UpdateInstallReceiver::class.java).apply {
                    putExtra("apk_path", apkFile.absolutePath)
                    putExtra("tag", release.tagName)
                }
                val pending = PendingIntent.getBroadcast(
                    context,
                    sessionId,
                    callbackIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                )
                session.commit(pending.intentSender)
            }
        } catch (e: Throwable) {
            publish(Status.Error("Installer error: ${e.message ?: e.javaClass.simpleName}", release))
        }
    }

    internal fun onInstallerResult(context: Context, statusCode: Int, message: String?, apkPath: String?) {
        val currentRel = when (val s = status) {
            is Status.Installing -> s.release
            is Status.ReadyToInstall -> s.release
            else -> null
        }
        when (statusCode) {
            PackageInstaller.STATUS_SUCCESS -> {
                apkPath?.let { File(it).delete() }
                publish(Status.UpToDate(installedVersionName(context)))
                Toast.makeText(context, "Vertical Rescue updated successfully!", Toast.LENGTH_LONG).show()
            }
            PackageInstaller.STATUS_FAILURE_CONFLICT,
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> {
                val file = apkPath?.let { File(it) }
                if (currentRel != null && file != null && file.exists()) {
                    val saved = exportToPublicDownloads(context, file, currentRel)
                    publish(
                        Status.NeedsCleanReinstall(
                            currentRel,
                            saved,
                            "Android blocked updating over an older conflicting build ($message)."
                        )
                    )
                } else {
                    publish(Status.Error("Conflicting version installed. Uninstall the old app first, then install.", currentRel))
                }
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                publish(if (currentRel != null) Status.Available(currentRel, installedVersionName(context)) else Status.Idle)
            }
            else -> {
                publish(Status.Error("Installation failed (${message ?: "code $statusCode"}).", currentRel))
            }
        }
    }
}

/** Receives Android PackageInstaller session callbacks (user confirmation prompt + final install outcome). */
class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            val confirmIntent = intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
            if (confirmIntent != null) {
                confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(confirmIntent)
            }
            return
        }
        val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        val apkPath = intent.getStringExtra("apk_path")
        AppUpdater.onInstallerResult(context, status, msg, apkPath)
    }
}
