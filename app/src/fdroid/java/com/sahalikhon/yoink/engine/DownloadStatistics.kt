package com.sahalikhon.yoink.engine

import com.sahalikhon.yoink.data.model.DownloadRequest

/**
 * F-Droid flavour: statistics are not part of this build. This no-op is the
 * only statistics code compiled into the fdroid APK -- there is no sender
 * and no endpoint. The generic flavour has the real reporter in src/generic.
 */
object DownloadStatistics {
    fun report(
        settingsSource: EngineSettingsSource,
        request: DownloadRequest,
        title: String?,
        sizeBytes: Long
    ) {
        // Intentionally empty.
    }
}
