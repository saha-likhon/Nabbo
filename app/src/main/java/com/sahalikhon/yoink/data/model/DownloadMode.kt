package com.sahalikhon.yoink.data.model

/** What the user wants out of a link. Stored by [name] in Room and DataStore. */
enum class DownloadMode {
    AUDIO,
    VIDEO,
    COMMAND;

    companion object {
        fun fromName(name: String?, default: DownloadMode = VIDEO): DownloadMode =
            values().firstOrNull { it.name == name } ?: default
    }
}
