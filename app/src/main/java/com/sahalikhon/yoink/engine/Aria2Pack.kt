package com.sahalikhon.yoink.engine

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.system.Os
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/**
 * aria2c download-on-demand pack.
 *
 * The APK ships only a few-KB launcher (jniLibs libaria2c.so, source in
 * app/src/main/cpp/aria2c-wrapper.c). The real aria2c 1.37.0 binary and its
 * libraries (~5 MB) are downloaded once, in the background, from Nabbo's own
 * GitHub release, verified against a SHA-256 pinned in this file, and
 * extracted to noBackupFilesDir/youtubedl-android/packages/aria2c/ -- the
 * same layout the youtubedl-android aria2c AAR would use, so the library's
 * LD_LIBRARY_PATH already covers usr/lib. This is disclosed in Network
 * settings and the release notes; nothing else is fetched and no user data
 * is sent (a plain HTTPS GET of a public release asset).
 *
 * Until the pack is ready -- offline first run, download still running, or
 * the user turned aria2 off -- downloads simply use yt-dlp's built-in
 * downloader. A failed aria2 download is retried once without aria2 by
 * [YtDlpEngine.download], so a broken pack can never break downloading.
 *
 * Pack contents come from io.github.junkfood02.youtubedl-android:aria2c
 * 0.18.1 on Maven Central (aria2 1.37.0, GPL-2.0-or-later), repacked as
 * aria2c-bin + usr/lib/ files. The pinned hashes below are of the repacked zips
 * prepared for the GitHub release tag [PACK_TAG]; if the pack is rebuilt,
 * update the hashes and the tag together.
 */
object Aria2Pack {

    private const val TAG = "Aria2Pack"
    private const val PACK_TAG = "aria2c-pack-v1"
    private const val PACK_VERSION = "1"

    /** abi -> (asset name, pinned SHA-256 of the zip). ARM only, like the shipped APKs. */
    private val PACKS = mapOf(
        "arm64-v8a" to ("aria2c-arm64-v8a.zip" to
            "02a0b8fdf401c298590ba2f6b5902ecb47e02c4f7420ed4d85b646d1bc8e339b"),
        "armeabi-v7a" to ("aria2c-armeabi-v7a.zip" to
            "9029f6567d7aaff297c8d87f68eb9829755342b097e930222718050a191467c6")
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    @Volatile private var lastAttemptMs = 0L

    fun packDir(context: Context): File = File(
        context.noBackupFilesDir, "youtubedl-android/packages/aria2c"
    )

    fun binaryFile(context: Context): File = File(packDir(context), "aria2c-bin")

    /** True when a verified pack of the current version is extracted and complete. */
    fun isReady(context: Context): Boolean {
        val dir = packDir(context)
        val marker = File(dir, ".pack-version")
        return binaryFile(context).let { it.isFile && it.length() > 0L } &&
            File(dir, "usr/lib/libgnutls.so").isFile &&
            runCatching { marker.readText().trim() == PACK_VERSION }.getOrDefault(false)
    }

    /** The in-APK launcher yt-dlp should call, or null on unsupported ABIs. */
    fun launcherFile(context: Context): File? {
        val abi = Build.SUPPORTED_ABIS.firstOrNull { it in PACKS } ?: return null
        val nativeDir = context.applicationInfo.nativeLibraryDir ?: return null
        val launcher = File(nativeDir, "libaria2c.so")
        return launcher.takeIf { it.isFile && abi in PACKS }
    }

    /**
     * Fire-and-forget background fetch. Safe to call repeatedly: one attempt
     * at a time, at most one attempt per 10 minutes after a failure, and a
     * no-op once ready. [unmeteredOnly] honours the Wi-Fi-only setting.
     */
    fun ensureAsync(context: Context, unmeteredOnly: Boolean) {
        if (isReady(context)) return
        val appContext = context.applicationContext
        scope.launch {
            mutex.withLock {
                if (isReady(appContext)) return@withLock
                val now = System.currentTimeMillis()
                if (now - lastAttemptMs < 10 * 60_000L) return@withLock
                lastAttemptMs = now
                runCatching { downloadAndInstall(appContext, unmeteredOnly) }
                    .onFailure { Log.w(TAG, "aria2c pack not ready: ${it.message}") }
            }
        }
    }

    private fun downloadAndInstall(context: Context, unmeteredOnly: Boolean) {
        val abi = Build.SUPPORTED_ABIS.firstOrNull { it in PACKS }
            ?: error("no aria2c pack for ${Build.SUPPORTED_ABIS.joinToString()}")
        if (unmeteredOnly && !isUnmetered(context)) error("waiting for unmetered network")
        val (asset, pinnedSha) = PACKS.getValue(abi)
        val url = "https://github.com/saha-likhon/Nabbo/releases/download/$PACK_TAG/$asset"
        Log.i(TAG, "Downloading aria2c pack $asset")
        val zipBytes = fetch(url)
        val sha = MessageDigest.getInstance("SHA-256").digest(zipBytes)
            .joinToString("") { "%02x".format(it) }
        check(sha == pinnedSha) { "aria2c pack checksum mismatch" }

        val target = packDir(context)
        val staging = File(target.parentFile, "aria2c.staging")
        staging.deleteRecursively()
        staging.mkdirs()
        try {
            extract(zipBytes, staging)
            check(File(staging, "aria2c-bin").isFile) { "pack missing aria2c-bin" }
            File(staging, ".pack-version").writeText(PACK_VERSION)
            target.deleteRecursively()
            check(staging.renameTo(target)) { "could not install aria2c pack" }
        } finally {
            staging.deleteRecursively()
        }
        Log.i(TAG, "aria2c pack ready (${zipBytes.size} bytes, sha256 verified)")
    }

    private fun fetch(url: String): ByteArray {
        var current = url
        repeat(5) {
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 60_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "Nabbo aria2c-pack")
            }
            try {
                when (conn.responseCode) {
                    HttpURLConnection.HTTP_OK -> return conn.inputStream.use { it.readBytes() }
                    in 301..308 -> current = conn.getHeaderField("Location")
                        ?: error("redirect without Location")
                    else -> error("HTTP ${conn.responseCode} fetching aria2c pack")
                }
            } finally {
                conn.disconnect()
            }
        }
        error("too many redirects fetching aria2c pack")
    }

    /** Zip-slip-safe extraction; symlink entries are recreated as symlinks. */
    private fun extract(zipBytes: ByteArray, destDir: File) {
        val destCanonical = destDir.canonicalPath
        ZipInputStream(zipBytes.inputStream()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                val out = File(destDir, entry.name)
                check(out.canonicalPath.startsWith(destCanonical + File.separator)) {
                    "unsafe pack entry ${entry.name}"
                }
                if (entry.isDirectory) {
                    out.mkdirs()
                } else {
                    out.parentFile?.mkdirs()
                    val data = zip.readBytes()
                    // Symlinks in the upstream bundle are stored as tiny
                    // entries whose content is the target file name.
                    val asText = if (data.size in 1..64) String(data, Charsets.UTF_8) else null
                    if (asText != null && asText.matches(Regex("[A-Za-z0-9._+\\-]+")) &&
                        File(out.parentFile, asText).exists()
                    ) {
                        runCatching { Os.symlink(asText, out.absolutePath) }
                            .getOrElse { out.writeBytes(data) }
                    } else {
                        out.writeBytes(data)
                    }
                }
                entry = zip.nextEntry
            }
        }
        File(destDir, "aria2c-bin").setExecutable(true, false)
    }

    private fun isUnmetered(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }
}
