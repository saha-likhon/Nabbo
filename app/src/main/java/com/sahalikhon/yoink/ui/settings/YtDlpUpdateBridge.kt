package com.sahalikhon.yoink.ui.settings

import com.sahalikhon.yoink.data.model.YtDlpChannel
import com.sahalikhon.yoink.di.AppContainer
import com.sahalikhon.yoink.engine.EngineUpdateChannel
import com.sahalikhon.yoink.engine.UpdateResultKind

/** UI state of the "Update now" row in General settings. */
sealed interface YtDlpUpdateState {
    object Idle : YtDlpUpdateState
    object Checking : YtDlpUpdateState
    data class Updated(val version: String?) : YtDlpUpdateState
    object UpToDate : YtDlpUpdateState
    data class Failed(val message: String?) : YtDlpUpdateState
}

sealed interface YtDlpUpdateResult {
    data class Updated(val version: String?) : YtDlpUpdateResult
    object UpToDate : YtDlpUpdateResult
    data class Failed(val message: String?) : YtDlpUpdateResult
}

/**
 * The only seam between Settings and the engine for yt-dlp updates.
 * [DefaultYtDlpUpdateBridge] delegates to the serialized `YtDlpUpdater`, so
 * manual updates share the same lock/channel handling as startup, fetch and
 * download updates.
 */
interface YtDlpUpdateBridge {
    /** Installed yt-dlp version, or null when the engine is not ready. */
    suspend fun currentVersion(): String?

    suspend fun update(channel: YtDlpChannel): YtDlpUpdateResult
}

class DefaultYtDlpUpdateBridge(private val container: AppContainer) : YtDlpUpdateBridge {

    override suspend fun currentVersion(): String? =
        container.ytDlpUpdater.refreshVersion()

    override suspend fun update(channel: YtDlpChannel): YtDlpUpdateResult {
        val engineChannel = when (channel) {
            YtDlpChannel.STABLE -> EngineUpdateChannel.STABLE
            YtDlpChannel.NIGHTLY -> EngineUpdateChannel.NIGHTLY
            YtDlpChannel.MASTER -> EngineUpdateChannel.MASTER
        }
        val result = container.ytDlpUpdater.update(engineChannel, force = true)
        return when (result.kind) {
            UpdateResultKind.UPDATED -> YtDlpUpdateResult.Updated(result.version)
            UpdateResultKind.UP_TO_DATE -> YtDlpUpdateResult.UpToDate
            else -> YtDlpUpdateResult.Failed(result.message ?: result.kind.name)
        }
    }
}
