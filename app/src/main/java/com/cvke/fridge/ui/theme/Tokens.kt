package com.cvke.fridge.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

internal val LightScheme = lightColorScheme(
    primary = Color(0xFF9D3C04),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFE0D3),
    onPrimaryContainer = Color(0xFF492414),
    secondary = Color(0xFF31604D),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD9EDE3),
    onSecondaryContainer = Color(0xFF15372A),
    tertiary = Color(0xFF6D4F30),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFF3E5D7),
    onTertiaryContainer = Color(0xFF3F2B15),
    error = Color(0xFFA12D32),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF751823),
    background = Color(0xFFFDF7F1),
    onBackground = Color(0xFF282018),
    surface = Color(0xFFFDF7F1),
    onSurface = Color(0xFF282018),
    surfaceVariant = Color(0xFFEAE2DA),
    onSurfaceVariant = Color(0xFF534A42),
    outline = Color(0xFF756C62),
    outlineVariant = Color(0xFFD1C7BE),
    scrim = Color(0xFF000000),
    inverseSurface = Color(0xFF302A25),
    inverseOnSurface = Color(0xFFFAF3EC),
    inversePrimary = Color(0xFFFFA885),
    surfaceDim = Color(0xFFDDD6CF),
    surfaceBright = Color(0xFFFFFDFC),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFEFEFD),
    surfaceContainer = Color(0xFFF3EBE3),
    surfaceContainerHigh = Color(0xFFEDE5DD),
    surfaceContainerHighest = Color(0xFFE9E0D8),
    surfaceTint = Color(0xFF9D3C04),
)

internal val DarkScheme = darkColorScheme(
    primary = Color(0xFFFEA986),
    onPrimary = Color(0xFF301307),
    primaryContainer = Color(0xFF532D1E),
    onPrimaryContainer = Color(0xFFFFE0D4),
    secondary = Color(0xFFA5CBBA),
    onSecondary = Color(0xFF002317),
    secondaryContainer = Color(0xFF283E34),
    onSecondaryContainer = Color(0xFFCCF2E1),
    tertiary = Color(0xFFD6BCA1),
    onTertiary = Color(0xFF2C1700),
    tertiaryContainer = Color(0xFF443526),
    onTertiaryContainer = Color(0xFFFDE2C8),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF1A1613),
    onBackground = Color(0xFFF7EFE8),
    surface = Color(0xFF1A1613),
    onSurface = Color(0xFFF7EFE8),
    surfaceVariant = Color(0xFF3A342D),
    onSurfaceVariant = Color(0xFFCEC4BA),
    outline = Color(0xFFA89D93),
    outlineVariant = Color(0xFF524A42),
    scrim = Color(0xFF000000),
    inverseSurface = Color(0xFFEFE8E1),
    inverseOnSurface = Color(0xFF26211C),
    inversePrimary = Color(0xFF934522),
    surfaceDim = Color(0xFF1A1613),
    surfaceBright = Color(0xFF433D38),
    surfaceContainerLowest = Color(0xFF130E0A),
    surfaceContainerLow = Color(0xFF25201B),
    surfaceContainer = Color(0xFF2C2721),
    surfaceContainerHigh = Color(0xFF342E29),
    surfaceContainerHighest = Color(0xFF3C3631),
    surfaceTint = Color(0xFFFEA986),
)

/**
 * The status colours that Material has no role for. They are the "fresh" green and the "expiring" amber of
 * FridgeFriend (#22C55E and #D97706) as Material custom colours, in harmony with the green of the scheme. "Expired"
 * is the error role of the scheme.
 */
@Immutable
data class StatusColors(
    /** Fresh: text and icons on a surface. */
    val success: Color,
    /** Expiring: text and icons on a surface. */
    val warning: Color,
    /** Expiring: the fill of a card or a tile. */
    val warningContainer: Color,
    /** Text and icons on [warningContainer]. */
    val onWarningContainer: Color,
)

internal val LightStatus = StatusColors(
    success = Color(0xFF006D34),
    warning = Color(0xFF835500),
    warningContainer = Color(0xFFFFDDB5),
    onWarningContainer = Color(0xFF2A1800),
)

internal val DarkStatus = StatusColors(
    success = Color(0xFF3EE27B),
    warning = Color(0xFFFFB955),
    warningContainer = Color(0xFF633F00),
    onWarningContainer = Color(0xFFFFDDB5),
)

/** Fixed sizes. */
object Size {
    /** The maximum width of the content of a screen, so that lines stay short on a wide screen. */
    val contentMax = 720.dp

    /**
     * The space at the bottom of a list on the tabs, so that the last item can scroll above the add button, which goes
     * 20 dp above the navigation bar: 20 dp and a margin of 24 dp.
     */
    val addButtonsClearance = 44.dp
}
