package com.sahalikhon.yoink.data.local

import androidx.room.TypeConverter
import com.sahalikhon.yoink.data.model.DownloadMode
import com.sahalikhon.yoink.data.model.DownloadStatus

/** Enums are stored as their [name] strings; unknown values fall back safely after downgrades. */
class Converters {
    @TypeConverter
    fun modeToString(mode: DownloadMode): String = mode.name

    @TypeConverter
    fun stringToMode(value: String): DownloadMode = DownloadMode.fromName(value)

    @TypeConverter
    fun statusToString(status: DownloadStatus): String = status.name

    @TypeConverter
    fun stringToStatus(value: String): DownloadStatus = DownloadStatus.fromName(value)
}
