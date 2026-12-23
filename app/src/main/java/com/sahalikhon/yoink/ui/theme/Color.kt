package com.sahalikhon.yoink.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/**
 * Variant 1 (minimal white + gold). Every value mirrors Part 1 `res/values/colors.xml` (light) and
 * `res/values-night/colors.xml` (dark) 1:1. Hex literals are used instead of colorResource() because
 * the in-app theme mode (Light/Dark) can differ from the system night mode that resource qualifiers follow.
 */
internal val YoinkLightScheme = lightColorScheme(
    primary = Color(0xFFF2B134), onPrimary = Color(0xFF000000),
    primaryContainer = Color(0xFFFFE9A6), onPrimaryContainer = Color(0xFF2E2200),
    secondary = Color(0xFF6B5D3A), onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFF4E7C2), onSecondaryContainer = Color(0xFF231A00),
    tertiary = Color(0xFF56633A), onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFD9E8B5), onTertiaryContainer = Color(0xFF141F00),
    background = Color(0xFFFFFFFF), onBackground = Color(0xFF000000),
    surface = Color(0xFFFFFFFF), onSurface = Color(0xFF000000),
    surfaceVariant = Color(0xFFF3EEDD), onSurfaceVariant = Color(0xFF4D4636),
    surfaceContainerLow = Color(0xFFFBF8EF), surfaceContainer = Color(0xFFF7F3E6), surfaceContainerHigh = Color(0xFFF1ECDC),
    outline = Color(0xFF7F7662), outlineVariant = Color(0xFFE0D8C2),
    error = Color(0xFFBA1A1A), onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6), onErrorContainer = Color(0xFF410002),
    inverseSurface = Color(0xFF33302A), inverseOnSurface = Color(0xFFF7F0E6), inversePrimary = Color(0xFFE9C349),
    scrim = Color(0xFF000000)
)

internal val YoinkDarkScheme = darkColorScheme(
    primary = Color(0xFFF2B134), onPrimary = Color(0xFF000000),
    primaryContainer = Color(0xFF574500), onPrimaryContainer = Color(0xFFFFE08B),
    secondary = Color(0xFFD7C6A0), onSecondary = Color(0xFF3A2F15),
    secondaryContainer = Color(0xFF51452A), onSecondaryContainer = Color(0xFFF4E7C2),
    tertiary = Color(0xFFBDCC9B), onTertiary = Color(0xFF293410),
    tertiaryContainer = Color(0xFF3F4B25), onTertiaryContainer = Color(0xFFD9E8B5),
    background = Color(0xFF0A0A0A), onBackground = Color(0xFFFFFFFF),
    surface = Color(0xFF0A0A0A), onSurface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFF4D4636), onSurfaceVariant = Color(0xFFD0C5AF),
    surfaceContainerLow = Color(0xFF161616), surfaceContainer = Color(0xFF161616), surfaceContainerHigh = Color(0xFF1F1F1F),
    outline = Color(0xFF999080), outlineVariant = Color(0xFF4D4636),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A), onErrorContainer = Color(0xFFFFDAD6),
    inverseSurface = Color(0xFFE8E2D5), inverseOnSurface = Color(0xFF33302A), inversePrimary = Color(0xFF8F6B00),
    scrim = Color(0xFF000000)
)

/** `yoink_success` (light / dark) for "added" confirmations. */
internal val YoinkSuccessLight = Color(0xFF3B7A3B)
internal val YoinkSuccessDark = Color(0xFF8FD18F)

/** `yoink_amoled_background`. */
internal val YoinkAmoledBlack = Color(0xFF000000)

/** Accent palettes for Look & feel. GOLD is the brand scheme above; the rest recolour the accent roles only. */
internal fun yoinkSchemeFor(palette: com.sahalikhon.yoink.data.model.ColorPalette, dark: Boolean) =
    when (palette) {
        com.sahalikhon.yoink.data.model.ColorPalette.GOLD -> if (dark) YoinkDarkScheme else YoinkLightScheme
        com.sahalikhon.yoink.data.model.ColorPalette.TEAL -> if (dark) YoinkDarkScheme.copy(
            primary = Color(0xFF4FD8C4), onPrimary = Color(0xFF00382F),
            primaryContainer = Color(0xFF00594C), onPrimaryContainer = Color(0xFF9CF2E2),
            secondary = Color(0xFFB0CCC6), secondaryContainer = Color(0xFF334B47),
            onSecondaryContainer = Color(0xFFCCE8E1), inversePrimary = Color(0xFF006A5E)
        ) else YoinkLightScheme.copy(
            primary = Color(0xFF00796B), onPrimary = Color(0xFFFFFFFF),
            primaryContainer = Color(0xFFA7F0E0), onPrimaryContainer = Color(0xFF00201B),
            secondary = Color(0xFF4A635E), secondaryContainer = Color(0xFFCCE8E1),
            onSecondaryContainer = Color(0xFF05201B), inversePrimary = Color(0xFF4FD8C4)
        )
        com.sahalikhon.yoink.data.model.ColorPalette.VIOLET -> if (dark) YoinkDarkScheme.copy(
            primary = Color(0xFFCDBDFF), onPrimary = Color(0xFF37265E),
            primaryContainer = Color(0xFF4E3D75), onPrimaryContainer = Color(0xFFE9DEFF),
            secondary = Color(0xFFCBC2DB), secondaryContainer = Color(0xFF494458),
            onSecondaryContainer = Color(0xFFE7DEF8), inversePrimary = Color(0xFF66548F)
        ) else YoinkLightScheme.copy(
            primary = Color(0xFF6750A4), onPrimary = Color(0xFFFFFFFF),
            primaryContainer = Color(0xFFE9DEFF), onPrimaryContainer = Color(0xFF22005D),
            secondary = Color(0xFF625B71), secondaryContainer = Color(0xFFE7DEF8),
            onSecondaryContainer = Color(0xFF1D192B), inversePrimary = Color(0xFFCDBDFF)
        )
        com.sahalikhon.yoink.data.model.ColorPalette.CORAL -> if (dark) YoinkDarkScheme.copy(
            primary = Color(0xFFFFB59D), onPrimary = Color(0xFF5C1A00),
            primaryContainer = Color(0xFF7A2E0E), onPrimaryContainer = Color(0xFFFFDBCF),
            secondary = Color(0xFFE7BDB1), secondaryContainer = Color(0xFF5D4037),
            onSecondaryContainer = Color(0xFFFFDBCF), inversePrimary = Color(0xFF9C4221)
        ) else YoinkLightScheme.copy(
            primary = Color(0xFFB33A12), onPrimary = Color(0xFFFFFFFF),
            primaryContainer = Color(0xFFFFDBCF), onPrimaryContainer = Color(0xFF390C00),
            secondary = Color(0xFF77574D), secondaryContainer = Color(0xFFFFDBCF),
            onSecondaryContainer = Color(0xFF2C150D), inversePrimary = Color(0xFFFFB59D)
        )
        com.sahalikhon.yoink.data.model.ColorPalette.BLUE -> if (dark) YoinkDarkScheme.copy(
            primary = Color(0xFFA8C7FA), onPrimary = Color(0xFF0A305F),
            primaryContainer = Color(0xFF274777), onPrimaryContainer = Color(0xFFD6E3FF),
            secondary = Color(0xFFBCC7DB), secondaryContainer = Color(0xFF3E4759),
            onSecondaryContainer = Color(0xFFD8E3F8), inversePrimary = Color(0xFF415F91)
        ) else YoinkLightScheme.copy(
            primary = Color(0xFF1B5FBF), onPrimary = Color(0xFFFFFFFF),
            primaryContainer = Color(0xFFD6E3FF), onPrimaryContainer = Color(0xFF001B3D),
            secondary = Color(0xFF555F71), secondaryContainer = Color(0xFFD8E3F8),
            onSecondaryContainer = Color(0xFF111C2C), inversePrimary = Color(0xFFA8C7FA)
        )
    }

/** Swatch colour shown in the palette picker (same in light and dark). */
internal fun yoinkPaletteSwatch(palette: com.sahalikhon.yoink.data.model.ColorPalette): Color =
    when (palette) {
        com.sahalikhon.yoink.data.model.ColorPalette.GOLD -> Color(0xFFF2B134)
        com.sahalikhon.yoink.data.model.ColorPalette.TEAL -> Color(0xFF009688)
        com.sahalikhon.yoink.data.model.ColorPalette.VIOLET -> Color(0xFF6750A4)
        com.sahalikhon.yoink.data.model.ColorPalette.CORAL -> Color(0xFFFF7043)
        com.sahalikhon.yoink.data.model.ColorPalette.BLUE -> Color(0xFF1B5FBF)
    }
