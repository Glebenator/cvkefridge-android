package com.cvke.fridge.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext

private val LocalStatusColors = staticCompositionLocalOf { LightStatus }
private val LocalWallpaper = staticCompositionLocalOf { false }
private val LocalKitchen = staticCompositionLocalOf { LightKitchen }
private val LocalBrandColors = staticCompositionLocalOf { LightBrand }

/** The colours of the app that have no Material role. All other colours come from `MaterialTheme.colorScheme`. */
object CvkeFridgeTheme {
    internal val usesWallpaper: Boolean
        @Composable @ReadOnlyComposable get() = LocalWallpaper.current

    internal val kitchen: KitchenColors
        @Composable @ReadOnlyComposable get() = LocalKitchen.current

    val status: StatusColors
        @Composable @ReadOnlyComposable get() = LocalStatusColors.current

    val brand: BrandColors
        @Composable @ReadOnlyComposable get() = LocalBrandColors.current
}

@Composable
fun CvkeFridgeTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    wallpaperColours: Boolean = true,
    content: @Composable () -> Unit,
) {
    val dynamic = wallpaperColours && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val scheme = when {
        dynamic -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkScheme
        else -> LightScheme
    }
    CompositionLocalProvider(
        LocalWallpaper provides dynamic,
        LocalStatusColors provides if (darkTheme) DarkStatus else LightStatus,
        LocalKitchen provides when {
            dynamic -> if (darkTheme) DarkKitchen else LightKitchen
            darkTheme -> WarmDarkKitchen
            else -> WarmLightKitchen
        },
        LocalBrandColors provides if (darkTheme) DarkBrand else LightBrand,
    ) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
