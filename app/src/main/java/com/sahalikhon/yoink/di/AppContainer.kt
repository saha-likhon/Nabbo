package com.sahalikhon.yoink.di

import android.content.Context
import com.sahalikhon.yoink.EngineState
import com.sahalikhon.yoink.YoinkApp
import com.sahalikhon.yoink.data.local.DownloadDao
import com.sahalikhon.yoink.data.local.YoinkDatabase
import com.sahalikhon.yoink.data.repository.DownloadRepository
import com.sahalikhon.yoink.data.repository.HistoryRepository
import com.sahalikhon.yoink.data.settings.SettingsRepository
import com.sahalikhon.yoink.data.settings.yoinkSettingsDataStore
import com.sahalikhon.yoink.engine.DownloadManager
import com.sahalikhon.yoink.engine.EngineSettingsSource
import com.sahalikhon.yoink.engine.QueueStore
import com.sahalikhon.yoink.engine.RepositoryQueueStore
import com.sahalikhon.yoink.engine.SettingsRepositoryEngineSource
import com.sahalikhon.yoink.engine.YtDlpEngine
import com.sahalikhon.yoink.engine.YtDlpUpdater
import com.sahalikhon.yoink.service.DownloadService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow

/**
 * Manual dependency wiring (merged Part 2 + Part 3 containers).
 * Everything is a lazy singleton so cold start only pays for what the first screen needs.
 * Access from anywhere with `(context.applicationContext as YoinkApp).container`
 * or the [Context.appContainer] extension below.
 */
class AppContainer(private val app: YoinkApp) {

    val appContext: Context get() = app

    /** Process-wide scope for work that must outlive any screen (queue, recovery, update checks). */
    val applicationScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // ------------------------------------------------------------------ Part 2 (data / settings)

    val database: YoinkDatabase by lazy { YoinkDatabase.build(app) }

    val downloadDao: DownloadDao by lazy { database.downloadDao() }

    val settingsRepository: SettingsRepository by lazy {
        SettingsRepository(app.yoinkSettingsDataStore)
    }

    val downloadRepository: DownloadRepository by lazy { DownloadRepository(downloadDao) }

    val historyRepository: HistoryRepository by lazy { HistoryRepository(downloadDao) }

    val engineState: StateFlow<EngineState> get() = app.engineState

    suspend fun ensureEngineReady(): Result<Unit> = app.ensureEngineReady()

    // ------------------------------------------------------------------ Part 3 (engine / service)

    val ytDlpEngine: YtDlpEngine by lazy { YtDlpEngine(appContext) }

    private val queueStore: QueueStore by lazy {
        RepositoryQueueStore(downloadRepository, downloadDao)
    }

    val engineSettingsSource: EngineSettingsSource by lazy {
        SettingsRepositoryEngineSource(settingsRepository)
    }

    val ytDlpUpdater: YtDlpUpdater by lazy {
        YtDlpUpdater(
            appContext = appContext,
            engine = ytDlpEngine,
            // Only an actually executing yt-dlp process blocks replacing the
            // engine file; queued/starting jobs wait on the updater lock.
            isBusy = { ytDlpEngine.isExecuting }
        )
    }

    val downloadManager: DownloadManager by lazy {
        DownloadManager(
            appContext = appContext,
            engine = ytDlpEngine,
            updater = ytDlpUpdater,
            store = queueStore,
            settingsSource = engineSettingsSource,
            scope = applicationScope,
            ensureService = { DownloadService.ensureRunning(appContext) }
        )
    }
}

val Context.appContainer: AppContainer
    get() = (applicationContext as YoinkApp).container
