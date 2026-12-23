package com.sahalikhon.yoink.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.sahalikhon.yoink.data.model.LookAndFeelSettings
import com.sahalikhon.yoink.data.model.ThemeMode

/** Extra semantic colour that Material 3 has no role for. Read with `LocalYoinkSuccess.current`. */
val LocalYoinkSuccess = staticCompositionLocalOf { YoinkSuccessLight }

/**
 * App theme. Driven by [LookAndFeelSettings] so a change made in Settings applies live.
 * Dynamic colour is API 31+ only and off by default; pure black only affects dark mode.
 */
@Composable
fun YoinkTheme(look: LookAndFeelSettings, content: @Composable () -> Unit) {
    val dark = when (look.themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val context = LocalContext.current
    // Dynamic colour is opt-in (default off): ON follows the wallpaper scheme
    // in both light and dark mode; OFF keeps the brand white/gold scheme.
    var scheme: ColorScheme = when {
        look.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        else -> yoinkSchemeFor(look.colorPalette, dark)
    }
    if (dark && look.pureBlackDark) {
        scheme = scheme.copy(
            background = YoinkAmoledBlack,
            surface = YoinkAmoledBlack,
            surfaceContainerLow = YoinkAmoledBlack
        )
    }

    // Keep status/navigation bar icons readable: dark icons on light surfaces, light icons on dark.
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = context.findActivity()?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !dark
            controller.isAppearanceLightNavigationBars = !dark
        }
    }

    // Same UI on every phone, whatever the brand, Android version, system
    // font size or display size (DPI) setting: cap how much those settings
    // may stretch the layout. Without this, a large system font or display
    // size makes text huge, rows cramped and options pushed off-screen on
    // some phones while looking fine on others.
    val systemDensity = androidx.compose.ui.platform.LocalDensity.current
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val widthDp = configuration.screenWidthDp.takeIf { it > 0 } ?: 360
    // If display-size settings shrink the usable width below ~360dp, scale
    // density down so the layout keeps the width it was designed for.
    val densityScale = if (widthDp < 360) {
        (widthDp / 360f).coerceIn(0.75f, 1f)
    } else {
        1f
    }
    val cappedDensity = androidx.compose.ui.unit.Density(
        density = systemDensity.density * densityScale,
        fontScale = systemDensity.fontScale.coerceIn(0.85f, 1.15f)
    )

    androidx.compose.runtime.CompositionLocalProvider(
        LocalYoinkSuccess provides (if (dark) YoinkSuccessDark else YoinkSuccessLight),
        androidx.compose.ui.platform.LocalDensity provides cappedDensity
    ) {
        MaterialTheme(colorScheme = scheme, typography = YoinkTypography, content = content)
    }
}

private fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

