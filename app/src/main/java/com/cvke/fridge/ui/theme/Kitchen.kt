// Colours for food categories and freshness indicators.
package com.cvke.fridge.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Freshness

@Immutable
internal data class Tint(val fill: Color, val ink: Color, val strong: Color)

@Immutable
internal data class KitchenColors(
    val mint: Tint,
    val apricot: Tint,
    val berry: Tint,
    val blue: Tint,
) {
    fun freshness(value: Freshness): Tint = when (value) {
        Freshness.EXPIRED -> berry
        Freshness.EXPIRING -> apricot
        Freshness.FRESH -> mint
        Freshness.NO_EXPIRY_DATE -> blue
    }
}

internal val LightKitchen = KitchenColors(
    mint = Tint(Color(0xFFCBF6E2), Color(0xFF074D36), Color(0xFF71E8B3)),
    apricot = Tint(Color(0xFFFFE6CE), Color(0xFF6C2E04), Color(0xFFFFBA70)),
    berry = Tint(Color(0xFFFFDFE3), Color(0xFF781029), Color(0xFFFF99A4)),
    blue = Tint(Color(0xFFD9E9FF), Color(0xFF153E78), Color(0xFFA6C6FF)),
)

internal val DarkKitchen = KitchenColors(
    mint = Tint(Color(0xFF133C31), Color(0xFFA1FFDA), Color(0xFF145740)),
    apricot = Tint(Color(0xFF462B19), Color(0xFFFFDEB9), Color(0xFF673911)),
    berry = Tint(Color(0xFF49232F), Color(0xFFFFD7DD), Color(0xFF792D40)),
    blue = Tint(Color(0xFF1D324F), Color(0xFFCAE3FF), Color(0xFF274979)),
)

internal val WarmLightKitchen = KitchenColors(
    mint = Tint(Color(0xFFE4EFE8), Color(0xFF27543E), Color(0xFFCCDFD2)),
    apricot = Tint(Color(0xFFFFF1D8), Color(0xFF794600), Color(0xFFFAE5BE)),
    berry = Tint(Color(0xFFFBE8E4), Color(0xFF902F30), Color(0xFFF6D9D4)),
    blue = Tint(Color(0xFFEDEAE5), Color(0xFF504A42), Color(0xFFDBD4CA)),
)

internal val WarmDarkKitchen = KitchenColors(
    mint = Tint(Color(0xFF25392F), Color(0xFFB4DDC4), Color(0xFF30483C)),
    apricot = Tint(Color(0xFF423320), Color(0xFFF9D29A), Color(0xFF503C24)),
    berry = Tint(Color(0xFF452826), Color(0xFFFFC1B9), Color(0xFF562F2E)),
    blue = Tint(Color(0xFF312F2B), Color(0xFFEAE2D9), Color(0xFF423D36)),
)

@Composable
@ReadOnlyComposable
internal fun ColorScheme.foodTone(category: Category): Tint = if (!CvkeFridgeTheme.usesWallpaper) {
    Tint(secondaryContainer, onSecondaryContainer, secondary)
} else when (category) {
    Category.PRODUCE, Category.BEVERAGE, Category.GRAINS, Category.LEFTOVERS ->
        Tint(primaryContainer, onPrimaryContainer, primary)
    Category.MEAT, Category.BAKERY, Category.SNACKS, Category.CONDIMENT ->
        Tint(tertiaryContainer, onTertiaryContainer, tertiary)
    Category.DAIRY, Category.CANNED, Category.BAKING, Category.MEALS, Category.OTHER ->
        Tint(secondaryContainer, onSecondaryContainer, secondary)
}
