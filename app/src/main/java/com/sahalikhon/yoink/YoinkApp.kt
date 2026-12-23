package com.sahalikhon.yoink

import android.app.Application
import com.sahalikhon.yoink.di.AppContainer
import com.sahalikhon.yoink.service.DownloadNotifications
import com.sahalikhon.yoink.util.AppError
import com.sahalikhon.yoink.util.CrashLog
import com.sahalikhon.yoink.util.AppErrorType
import com.sahalikhon.yoink.data.model.YtDlpChannel
import com.sahalikhon.yoink.engine.EngineUpdateChannel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.CancellationException

sealed interface EngineState {
    object Idle : EngineState
    object Initializing : EngineState
    object Ready : EngineState
    data class Failed(val error: AppError) : EngineState
}

class YoinkApp : Application() {

    lateinit var container: AppContainer
        private set

    private val engineMutex = Mutex()
    private val _engineState = MutableStateFlow<EngineState>(EngineState.Idle)
    val engineState: StateFlow<EngineState> = _engineState.asStateFlow()

    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        container = AppContainer(this)
        // One notification-channel set for the whole app (yoink_progress +
        // yoink_result), created in exactly one place. DownloadService calls
        // the same ensureChannels(), which is idempotent.
        DownloadNotifications(this).ensureChannels()
        // Anything that was mid-download when the process died goes back to the queue.
        container.applicationScope.launch {
            runCatching { container.downloadRepository.recoverInterrupted() }
        }
        // Prewarm yt-dlp/Python at start so the first configure sheet does
        // not pay engine extraction. Engine updates are background-only:
        // fetching/downloading must never wait for an update check.
        container.applicationScope.launch(Dispatchers.IO) {
            // Let the first frame draw before competing for CPU/flash with
            // engine extraction on low-end phones; sheet prewarm covers the
            // configure path if the user is faster than this.
            kotlinx.coroutines.delay(1_200)
            runCatching { container.ytDlpEngine.prewarm() }
            // aria2c pack (~5 MB) downloads once in the background so the
            // APK stays small; disclosed in Network settings. Downloads
            // work normally until it is ready.
            runCatching {
                val s = container.settingsRepository.current()
                if (s.network.useAria2) {
                    com.sahalikhon.yoink.engine.Aria2Pack.ensureAsync(
                        this@YoinkApp, unmeteredOnly = s.network.wifiOnly
                    )
                }
            }
            runCatching {
                val s = container.settingsRepository.current()
                val channel = when (s.general.ytDlpChannel) {
                    YtDlpChannel.STABLE -> EngineUpdateChannel.STABLE
                    YtDlpChannel.NIGHTLY -> EngineUpdateChannel.NIGHTLY
                    YtDlpChannel.MASTER -> EngineUpdateChannel.MASTER
                }
                kotlinx.coroutines.delay(15_000)
                if (!container.ytDlpEngine.isExecuting) {
                    container.ytDlpUpdater.updateInBackgroundIfDue(channel, s.general.ytDlpAutoUpdate)
                }
            }
        }
    }

    /**
     * Lazily and safely initialises the download engine through the single
     * YtDlpEngine path (which also migrates a stale installed yt-dlp).
     * The first call extracts the bundled Python/yt-dlp/FFmpeg (slow, runs on IO); later calls return at once.
     * A failed attempt is reported as [EngineState.Failed] and retried on the next call.
     */
    suspend fun ensureEngineReady(): Result<Unit> {
        if (_engineState.value is EngineState.Ready) return Result.success(Unit)
        return engineMutex.withLock {
            if (_engineState.value is EngineState.Ready) return@withLock Result.success(Unit)
            _engineState.value = EngineState.Initializing
            withContext(Dispatchers.IO) {
                try {
                    container.ytDlpEngine.ensureInitialized()
                    _engineState.value = EngineState.Ready
                    Result.success(Unit)
                } catch (e: CancellationException) {
                    _engineState.value = EngineState.Idle
                    throw e
                } catch (e: Throwable) {
                    val error = AppError(AppErrorType.ENGINE_NOT_READY, e.message, e)
                    _engineState.value = EngineState.Failed(error)
                    Result.failure<Unit>(error)
                }
            }
        }
    }
}
