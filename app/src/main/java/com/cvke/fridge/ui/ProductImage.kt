// Load the product photo or show the food category image.
package com.cvke.fridge.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.cvke.fridge.core.Category
import com.cvke.fridge.photo.PhotoLoader
import com.cvke.fridge.photo.ProductPhoto

val LocalPhotoLoader = staticCompositionLocalOf<PhotoLoader?> { null }

@Composable
fun rememberPhoto(photo: ProductPhoto?, width: Int, height: Int): ImageBitmap? {
    val loader = LocalPhotoLoader.current
    if (photo == null || loader == null || width <= 0 || height <= 0) return null
    var bitmap by remember(photo, width, height) { mutableStateOf(loader.cached(photo, width, height)) }
    LaunchedEffect(photo, width, height) { if (bitmap == null) bitmap = loader.load(photo, width, height) }
    return bitmap
}

@Composable
fun ProductTile(
    photo: ProductPhoto?,
    category: Category,
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
) {
    val pixels = with(LocalDensity.current) { size.roundToPx() }
    val bitmap = rememberPhoto(photo, pixels, pixels)
    if (bitmap == null) {
        FoodArt(name, category, modifier, size)
    } else {
        Image(
            bitmap,
            contentDescription = null,
            modifier.size(size).clip(RoundedCornerShape(size * 0.3f)),
            contentScale = ContentScale.Crop,
        )
    }
}

@Composable
fun ProductPhotoImage(photo: ProductPhoto, shape: Shape, placeholder: Color, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.clip(shape).background(placeholder)) {
        val bitmap = rememberPhoto(photo, constraints.maxWidth, constraints.maxHeight)
        if (bitmap != null) {
            Image(bitmap, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}
