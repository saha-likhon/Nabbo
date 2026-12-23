package com.sahalikhon.yoink.util

import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.sahalikhon.yoink.data.model.AppLanguage

/**
 * Applies the in-app language through AppCompat per-app locales (works on every API level).
 * AppCompat stores the choice itself (system storage on API 33+, AppLocalesMetadataHolderService below that),
 * so nothing has to be re-applied at app start. Must be called on the main thread.
 * Host activities must extend AppCompatActivity to be recreated with the new locale.
 */
object LocaleManager {

    fun apply(language: AppLanguage) {
        if (currentLanguage() == language) return
        if (language == AppLanguage.SYSTEM) {
            // Empty list = no per-app override, the device language applies.
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList())
        } else {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(language.tag))
        }
    }

    /** The language AppCompat currently applies. SYSTEM when no override is set. */
    fun currentLanguage(): AppLanguage {
        val locales = AppCompatDelegate.getApplicationLocales()
        if (locales.isEmpty) return AppLanguage.SYSTEM
        return AppLanguage.fromTag(locales[0]?.language)
    }
}
