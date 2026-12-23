package com.sahalikhon.yoink.data.model

/** Lifecycle of a queue item. Names are persisted and referenced by DAO SQL; do not rename. */
enum class DownloadStatus(val isActive: Boolean, val isRunning: Boolean = false) {
    QUEUED(isActive = true),
    FETCHING_INFO(isActive = true, isRunning = true),
    DOWNLOADING(isActive = true, isRunning = true),
    PROCESSING(isActive = true, isRunning = true),
    PAUSED(isActive = true),
    COMPLETED(isActive = false),
    FAILED(isActive = false),
    CANCELED(isActive = false);

    val isTerminal: Boolean get() = !isActive
    val isRetryable: Boolean get() = this == FAILED || this == CANCELED || this == PAUSED

    companion object {
        val ACTIVE: Set<DownloadStatus> = values().filter { it.isActive }.toSet()
        val RUNNING: Set<DownloadStatus> = values().filter { it.isRunning }.toSet()
        val TERMINAL: Set<DownloadStatus> = values().filter { it.isTerminal }.toSet()

        fun fromName(name: String?, default: DownloadStatus = QUEUED): DownloadStatus =
            values().firstOrNull { it.name == name } ?: default
    }
}
