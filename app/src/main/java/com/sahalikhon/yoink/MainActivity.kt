package com.sahalikhon.yoink

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.sahalikhon.yoink.data.model.AppLanguage
import com.sahalikhon.yoink.feature.FloatingButtonService
import com.sahalikhon.yoink.feature.PinGate
import com.sahalikhon.yoink.feature.PrivacyStore
import com.sahalikhon.yoink.data.model.AppSettings
import com.sahalikhon.yoink.ui.navigation.SharedLink
import com.sahalikhon.yoink.ui.navigation.YoinkNavHost
import com.sahalikhon.yoink.ui.permissions.PermissionIntroScreen
import com.sahalikhon.yoink.ui.permissions.shouldShowPermissionIntro
import com.sahalikhon.yoink.ui.theme.YoinkTheme
import com.sahalikhon.yoink.util.LocaleManager
import com.sahalikhon.yoink.util.UrlExtractor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Single activity. Extends AppCompatActivity because Part 5's language switch (AppCompat per-app locales)
 * needs it below API 33. Also receives ACTION_SEND text from ShareActivity's "Choose options".
 */
class MainActivity : AppCompatActivity() {

    private var incomingLink by mutableStateOf<SharedLink?>(null)
    private var openBrowser by mutableStateOf(false)
    private var unlocked by mutableStateOf(sessionUnlocked)
    private var linkCounter = 0L

    /** (newVersion, releaseUrl) when the GitHub check found a newer release. */
    private var availableUpdate by mutableStateOf<Pair<String, String>?>(cachedUpdate)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val container = (application as YoinkApp).container
        if (!managerStarted) {
            managerStarted = true
            container.downloadManager.start()
        }

        // Rotation re-delivers the same intent, and so does re-opening from Recents: only act on a fresh launch.
        val fromHistory = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (savedInstanceState == null && !fromHistory) handleIntent(intent)

        // Belt and braces: AppCompat already persists the locale. LocaleManager.apply is a no-op when it matches,
        // so this can recreate at most once and never loops.
        lifecycleScope.launch {
            val language = container.settingsRepository.current().lookAndFeel.language
            // SYSTEM means "no per-app locale". LocaleManager.currentLanguage()
            // cannot tell that apart from English, so only clear a locale that
            // is actually set — otherwise this would re-apply on every start.
            if (language != AppLanguage.SYSTEM ||
                !AppCompatDelegate.getApplicationLocales().isEmpty
            ) {
                LocaleManager.apply(language)
            }
        }

        checkForAppUpdate(container)
        FloatingButtonService.startIfEnabled(this)
        publishShareShortcut()

        setContent {
            // Draw nothing until the saved theme is known, so a dark-mode user never sees a light flash.
            val settings by container.settingsRepository.settings
                .collectAsStateWithLifecycle<AppSettings?>(initialValue = null)
            settings?.let { s ->
                YoinkTheme(look = s.lookAndFeel) {
                    var showPermissionIntro by androidx.compose.runtime.remember {
                        mutableStateOf(shouldShowPermissionIntro(this@MainActivity))
                    }
                    val lockRequired = PrivacyStore.appLockEnabled(this@MainActivity) && !unlocked
                    if (lockRequired) {
                        PinGate(
                            title = getString(R.string.b11_unlock_title),
                            onUnlocked = { unlocked = true; sessionUnlocked = true }
                        )
                    } else if (showPermissionIntro) {
                        PermissionIntroScreen(onDone = { showPermissionIntro = false })
                    } else YoinkNavHost(
                        container = container,
                        incomingLink = incomingLink,
                        onIncomingLinkConsumed = { incomingLink = null },
                        openBrowser = openBrowser,
                        onBrowserOpened = { openBrowser = false }
                    )
                    if (!lockRequired) availableUpdate?.let { (version, url) ->
                        AlertDialog(
                            onDismissRequest = { availableUpdate = null; cachedUpdate = null },
                            title = { Text(stringResource(R.string.fixb_app_update_title, version)) },
                            text = {
                                Text(
                                    stringResource(
                                        R.string.fixb_app_update_body, BuildConfig.VERSION_NAME
                                    )
                                )
                            },
                            confirmButton = {
                                TextButton(onClick = {
                                    availableUpdate = null
                                    cachedUpdate = null
                                    runCatching {
                                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                    }
                                }) { Text(stringResource(R.string.fixb_app_update_download)) }
                            },
                            dismissButton = {
                                TextButton(onClick = { availableUpdate = null; cachedUpdate = null }) {
                                    Text(stringResource(R.string.fixb_app_update_later))
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        backgroundedAt = System.currentTimeMillis()
    }

    override fun onStart() {
        super.onStart()
        // Re-lock after a minute in the background (rotation and quick
        // trips to system settings/player do not re-lock).
        val away = System.currentTimeMillis() - backgroundedAt
        if (backgroundedAt > 0 && away > 60_000) {
            sessionUnlocked = false
            unlocked = false
        }
    }

    /** Direct-share row needs a published dynamic shortcut with the category. */
    private fun publishShareShortcut() {
        runCatching {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                setClassName(
                    this@MainActivity,
                    "com.sahalikhon.yoink.ui.share.ShareActivity"
                )
            }
            val shortcut = androidx.core.content.pm.ShortcutInfoCompat.Builder(
                this, "share_download"
            )
                .setShortLabel(getString(R.string.share_title))
                .setLongLabel(getString(R.string.share_title))
                .setIcon(
                    androidx.core.graphics.drawable.IconCompat.createWithResource(
                        this, R.mipmap.ic_launcher
                    )
                )
                .setCategories(setOf("com.sahalikhon.yoink.category.SHARE_DOWNLOAD"))
                .setIntent(intent)
                .build()
            androidx.core.content.pm.ShortcutManagerCompat.pushDynamicShortcut(this, shortcut)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    /** ACTION_SEND with text type and EXTRA_TEXT -> first valid link. Anything else just opens Home normally. */
    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.action == com.sahalikhon.yoink.feature.FloatingButtonService.ACTION_FROM_FLOATING) {
            // Read the clipboard now that Yoink is in the foreground and
            // open the download sheet for the copied link, if any.
            window.decorView.post {
                val clipboard = getSystemService(android.content.ClipboardManager::class.java)
                val text = clipboard?.primaryClip
                    ?.takeIf { it.itemCount > 0 }
                    ?.getItemAt(0)?.coerceToText(this)?.toString()
                UrlExtractor.extractFirst(text)?.let { url ->
                    incomingLink = SharedLink(url = url, nonce = ++linkCounter)
                }
            }
            return
        }
        if (intent.action == "com.sahalikhon.yoink.action.OPEN_BROWSER") {
            openBrowser = true
            return
        }
        if (intent.action != Intent.ACTION_SEND || intent.type?.startsWith("text/") != true) return
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString() ?: return
        val url = UrlExtractor.extractFirst(text) ?: return
        incomingLink = SharedLink(url = url, nonce = ++linkCounter)
    }

    /**
     * "Check for app updates" (About settings): one lightweight GitHub
     * releases check per process when the toggle is on. Any failure
     * (offline, rate limit, bad JSON) is silent.
     */
    private fun checkForAppUpdate(container: com.sahalikhon.yoink.di.AppContainer) {
        if (updateCheckStarted) return
        updateCheckStarted = true
        lifecycleScope.launch {
            val found = withContext(Dispatchers.IO) {
                runCatching {
                    if (!container.settingsRepository.current().general.appAutoUpdateCheck) {
                        return@runCatching null
                    }
                    // Nabbo was formerly Yoink. Try the new repo name first,
                    // fall back to the old one: before the GitHub repo rename
                    // the new name 404s and the old one answers; after the
                    // rename the new name answers directly (and GitHub also
                    // redirects the old name, so older installs keep working).
                    fun fetchBest(repo: String): Pair<String, String>? {
                        val connection = URL(
                            "https://api.github.com/repos/saha-likhon/$repo/releases?per_page=10"
                        ).openConnection() as HttpURLConnection
                        try {
                            connection.connectTimeout = 5_000
                            connection.readTimeout = 5_000
                            connection.setRequestProperty("Accept", "application/vnd.github+json")
                            connection.setRequestProperty(
                                "User-Agent", "Nabbo/" + BuildConfig.VERSION_NAME
                            )
                            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                                return null
                            }
                            val body = connection.inputStream.bufferedReader().use { it.readText() }
                            val releases = JSONArray(body)
                            var best: Pair<String, String>? = null
                            for (i in 0 until releases.length()) {
                                val json = releases.optJSONObject(i) ?: continue
                                if (json.optBoolean("draft")) continue
                                val version = json.optString("tag_name").trim()
                                    .removePrefix("v").removePrefix("V")
                                if (version.isEmpty()) continue
                                if (compareVersions(version, BuildConfig.VERSION_NAME) <= 0) continue
                                if (best == null || compareVersions(version, best.first) > 0) {
                                    val url = json.optString("html_url").trim().ifEmpty {
                                        "https://github.com/saha-likhon/$repo/releases/latest"
                                    }
                                    best = version to url
                                }
                            }
                            return best
                        } finally {
                            connection.disconnect()
                        }
                    }
                    fetchBest("Nabbo") ?: fetchBest("Yoink")
                }.getOrNull()
            }
            if (found != null) {
                cachedUpdate = found
                availableUpdate = found
            }
        }
    }

    private companion object {
        @Volatile
        var managerStarted = false

        @Volatile
        var updateCheckStarted = false

        @Volatile
        var cachedUpdate: Pair<String, String>? = null

        // Survives rotation (same process), resets on process death.
        @Volatile
        var sessionUnlocked = false

        @Volatile
        var backgroundedAt = 0L

        /**
         * Numeric version compare, pre-release aware:
         * 0.2.0 > 0.2.0-beta.1 > 0.1.0-beta.1. Returns >0 when [a] is newer.
         */
        fun compareVersions(a: String, b: String): Int {
            fun parts(v: String): Pair<List<Int>, List<String>> {
                val core = v.substringBefore('-').substringBefore('+')
                val pre = v.substringAfter('-', "").substringBefore('+')
                return core.split('.').map { it.toIntOrNull() ?: 0 } to
                    if (pre.isEmpty()) emptyList() else pre.split('.')
            }
            val (coreA, preA) = parts(a)
            val (coreB, preB) = parts(b)
            for (i in 0 until maxOf(coreA.size, coreB.size)) {
                val diff = (coreA.getOrElse(i) { 0 }).compareTo(coreB.getOrElse(i) { 0 })
                if (diff != 0) return diff
            }
            if (preA.isEmpty() && preB.isEmpty()) return 0
            if (preA.isEmpty()) return 1 // release beats pre-release
            if (preB.isEmpty()) return -1
            for (i in 0 until maxOf(preA.size, preB.size)) {
                val x = preA.getOrNull(i) ?: return -1
                val y = preB.getOrNull(i) ?: return 1
                val xn = x.toIntOrNull()
                val yn = y.toIntOrNull()
                // SemVer: numeric identifiers compare numerically and rank
                // below alphanumeric ones (beta.2 < beta.11, 1 < alpha).
                val diff = when {
                    xn != null && yn != null -> xn.compareTo(yn)
                    xn != null -> -1
                    yn != null -> 1
                    else -> x.compareTo(y)
                }
                if (diff != 0) return diff
            }
            return 0
        }
    }
}
