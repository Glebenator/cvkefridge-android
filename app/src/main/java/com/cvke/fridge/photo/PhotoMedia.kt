// Take or select a product photo through Android.
package com.cvke.fridge.photo

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.LruCache
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.createBitmap
import com.cvke.fridge.photo.PhotoFiles.EXTENSION
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.UUID
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class PickPhoto : ActivityResultContract<Unit, Uri?>() {
    private val picker = PickVisualMedia()
    private val request = PickVisualMediaRequest.Builder().setMediaType(PickVisualMedia.ImageOnly).build()

    override fun createIntent(context: Context, input: Unit): Intent = picker.createIntent(context, request)

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? = picker.parseResult(resultCode, intent)
}

class CameraCaptures(
    private val directory: File,
    private val authority: String,
    private val uriOf: (File) -> Uri,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = System::currentTimeMillis,
) {
    suspend fun newCapture(): Uri = withContext(io) {
        directory.mkdirs()
        uriOf(File(directory, "${UUID.randomUUID()}$EXTENSION"))
    }

    suspend fun discard(uri: Uri) {
        if (uri.authority != authority) return
        val name = uri.lastPathSegment ?: return
        if (!name.endsWith(EXTENSION) || '/' in name) return
        withContext(io) { File(directory, name).delete() }
    }

    suspend fun clean() = withContext(io) {
        directory.deleteOlderThan(now() - PHOTO_MAX_AGE_MILLIS)
    }
}

class PhotoEncoder(private val resolver: ContentResolver) {
    fun encode(uri: Uri, out: OutputStream) {
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
            val (width, height) = PhotoFiles.targetSize(info.size.width, info.size.height)
            decoder.setTargetSize(width, height)
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
        }
        val opaque = if (bitmap.hasAlpha()) onWhite(bitmap) else bitmap
        try {
            if (!opaque.compress(Bitmap.CompressFormat.JPEG, PhotoFiles.QUALITY, out)) throw IOException("The photo could not be encoded")
        } finally {
            if (opaque !== bitmap) opaque.recycle()
            bitmap.recycle()
        }
    }

    private fun onWhite(bitmap: Bitmap): Bitmap {
        val result = createBitmap(bitmap.width, bitmap.height)
        Canvas(result).apply {
            drawColor(Color.WHITE)
            drawBitmap(bitmap, 0f, 0f, null)
        }
        return result
    }
}

class PhotoLoader(private val io: CoroutineDispatcher = Dispatchers.IO) {
    private val cache = object : LruCache<String, ImageBitmap>((Runtime.getRuntime().maxMemory() / 1024 / 8).toInt()) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.asAndroidBitmap().allocationByteCount / 1024
    }

    fun cached(photo: ProductPhoto, width: Int, height: Int): ImageBitmap? = cache.get(key(photo, width, height))

    suspend fun load(photo: ProductPhoto, width: Int, height: Int): ImageBitmap? {
        val key = key(photo, width, height)
        cache.get(key)?.let { return it }
        return withContext(io) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(photo.path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null
            val options = BitmapFactory.Options().apply {
                inSampleSize = PhotoFiles.sampleSize(bounds.outWidth, bounds.outHeight, width, height)
            }
            val bitmap = BitmapFactory.decodeFile(photo.path, options) ?: return@withContext null
            bitmap.prepareToDraw()
            bitmap.asImageBitmap().also { cache.put(key, it) }
        }
    }

    private fun key(photo: ProductPhoto, width: Int, height: Int) = "${photo.path}@${width}x$height"
}
