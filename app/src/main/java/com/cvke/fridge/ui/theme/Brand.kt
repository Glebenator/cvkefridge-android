// Draw the brand graphics and control their motion.
package com.cvke.fridge.ui.theme

import android.graphics.Bitmap
import android.provider.Settings
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.cvke.fridge.R
import kotlin.random.Random

@Immutable
data class BrandColors(val houseBlue: Color, val apricot: Color, val houseInk: Color, val gradientEnd: Color)

internal val LightBrand = BrandColors(
    houseBlue = Color(0xFF0A5CFF),
    apricot = Color(0xFFD9661F),
    houseInk = Color(0xFF161A1F),
    gradientEnd = Color(0xFFC6904B),
)

internal val DarkBrand = BrandColors(
    houseBlue = Color(0xFF6F9BFF),
    apricot = Color(0xFFF5A578),
    houseInk = Color(0xFFE9EDF1),
    gradientEnd = Color(0xFFDBA75E),
)

object Motion {
    const val ENTER_MILLIS = 340

    const val EXIT_MILLIS = 240

    const val BRAND_LOOP_MILLIS = 2400

    val standard = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)
}

@Composable
fun motionEnabled(): Boolean {
    val resolver = LocalContext.current.contentResolver
    return remember(resolver) { Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f }
}

private val GradientStart = Color(0xFF53D181)
private val GradientEnd = Color(0xFFDBA75E)
private val GradientInk = Color(0xFF161A1F)

private val SweepStops: Array<Pair<Float, Color>> = Array(25) { index ->
    val offset = index / 24f
    val position = ((offset - 1f / 3f) % 1f + 1f) % 1f
    val toEnd = if (position < 0.5f) 2f * position else 2f - 2f * position
    offset to lerp(GradientStart, GradientEnd, toEnd)
}

private val Grain: ShaderBrush by lazy {
    val side = 64
    val random = Random(7)
    val pixels = IntArray(side * side) { random.nextInt(36) shl 24 }
    val noise = Bitmap.createBitmap(pixels, side, side, Bitmap.Config.ARGB_8888).asImageBitmap()
    ShaderBrush(ImageShader(noise, TileMode.Repeated, TileMode.Repeated))
}

fun Modifier.brandGradient(shape: Shape): Modifier = clip(shape).drawWithCache {
    val sweep = Brush.sweepGradient(*SweepStops, center = Offset(size.width * 0.55f, size.height * 0.55f))
    onDrawBehind {
        drawRect(sweep)
        drawRect(Grain)
    }
}

@Composable
fun BrandTile(modifier: Modifier = Modifier, size: Dp = 64.dp) {
    Box(modifier.size(size).brandGradient(RoundedCornerShape(size * 0.22f)), contentAlignment = Alignment.Center) {
        Icon(painterResource(R.drawable.ic_fridge), contentDescription = null, Modifier.size(size * 0.5f), tint = GradientInk)
    }
}

@Composable
fun SliceComposition(modifier: Modifier = Modifier) {
    val brand = CvkeFridgeTheme.brand
    val drift: State<Float> = if (motionEnabled()) {
        rememberInfiniteTransition(label = "brand loop").animateFloat(
            initialValue = 5f,
            targetValue = 11f,
            animationSpec = infiniteRepeatable(tween(Motion.BRAND_LOOP_MILLIS, easing = EaseInOut), RepeatMode.Reverse),
            label = "slice",
        )
    } else {
        remember { mutableFloatStateOf(6f) }
    }
    Canvas(modifier.size(96.dp, 64.dp)) {
        val unit = size.width / 96f
        val radius = 22f * unit
        val centre = Offset(26f * unit, 32f * unit)
        val disc = Size(radius * 2, radius * 2)
        drawArc(brand.houseBlue, startAngle = 35f, sweepAngle = 290f, useCenter = true, topLeft = centre - Offset(radius, radius), size = disc)
        drawArc(
            brand.apricot,
            startAngle = -35f,
            sweepAngle = 70f,
            useCenter = true,
            topLeft = centre + Offset(drift.value * unit - radius, -radius),
            size = disc,
        )
        drawCircle(brand.houseInk, radius = 3.5f * unit, center = Offset(84f * unit, 14f * unit))
        drawRoundRect(
            brand.houseInk,
            topLeft = Offset(74f * unit, 46f * unit),
            size = Size(18f * unit, 6f * unit),
            cornerRadius = CornerRadius(3f * unit),
        )
    }
}

@Composable
fun BrandSpinner(modifier: Modifier = Modifier, size: Dp = 20.dp) {
    val green = MaterialTheme.colorScheme.primary
    val end = CvkeFridgeTheme.brand.gradientEnd
    val turn: State<Float> = if (motionEnabled()) {
        rememberInfiniteTransition(label = "spinner").animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(1000, easing = LinearEasing)),
            label = "turn",
        )
    } else {
        remember { mutableFloatStateOf(0f) }
    }
    Canvas(modifier.size(size).progressSemantics()) {
        val stroke = this.size.minDimension * 0.12f
        rotate(turn.value) {
            drawArc(
                Brush.sweepGradient(0f to green.copy(alpha = 0f), 0.7f to green, 1f to end),
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(stroke / 2, stroke / 2),
                size = Size(this.size.width - stroke, this.size.height - stroke),
                style = Stroke(stroke, cap = StrokeCap.Butt),
            )
        }
    }
}

@Composable
fun IconTile(@DrawableRes icon: Int, container: Color, content: Color, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    Box(modifier.size(size).background(container, RoundedCornerShape(size * 0.3f)), contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), contentDescription = null, Modifier.size(size * 0.5f), tint = content)
    }
}
