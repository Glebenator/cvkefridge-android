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

/**
 * Opens the photo picker of Android for one picture. The picker gives the app only the picture that the person
 * selects, so the app needs no storage permission. On a phone with no photo picker, Android opens its document picker,
 * which also needs no permission. The result is the address of the picture, or null when the person selected nothing.
 * The app reads the picture one time and keeps a copy (see [PhotoEncoder]).
 */
class PickPhoto : ActivityResultContract<Unit, Uri?>() {
    private val picker = PickVisualMedia()
    private val request = PickVisualMediaRequest.Builder().setMediaType(PickVisualMedia.ImageOnly).build()

    override fun createIntent(context: Context, input: Unit): Intent = picker.createIntent(context, request)

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? = picker.parseResult(resultCode, intent)
}

/**
 * The files into which the camera app writes a picture for a product photo. Each picture gets a new file in a
 * [directory] of the cache of the app, and the camera app gets its address through the FileProvider of the app
 * ([authority]). The app reads the picture one time and makes the photo from it (see [PhotoEncoder]). Then the file goes.
 *
 * A file can stay when the app stops while the camera app is open and the person does not come back. [clean] deletes
 * such files at the next start.
 *
 * @param uriOf Gives the address of a file through the FileProvider.
 */
class CameraCaptures(
    private val directory: File,
    private val authority: String,
    private val uriOf: (File) -> Uri,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** Makes the address of a new file for a picture. The camera app makes the file. */
    suspend fun newCapture(): Uri = withContext(io) {
        directory.mkdirs()
        uriOf(File(directory, "${UUID.randomUUID()}$EXTENSION"))
    }

    /** Deletes the file of a picture of the camera. The address of a picture from another source changes nothing. */
    suspend fun discard(uri: Uri) {
        if (uri.authority != authority) return
        val name = uri.lastPathSegment ?: return
        if (!name.endsWith(EXTENSION) || '/' in name) return
        withContext(io) { File(directory, name).delete() }
    }

    /** Deletes the pictures that are older than one day. A picture of now can still come back from the camera app. */
    suspend fun clean() = withContext(io) {
        directory.deleteOlderThan(now() - PHOTO_MAX_AGE_MILLIS)
    }
}

/**
 * Makes the JPEG of a product photo from a picture that the person selected. [ImageDecoder] reads the picture and
 * turns it as its EXIF orientation says, and it decodes it at the size of the photo, so a very large picture needs
 * little memory. The JPEG has no metadata: the location, the time, and the camera of the picture do not go into it.
 */
class PhotoEncoder(private val resolver: ContentResolver) {
    /**
     * Writes the photo of the picture at [uri] to [out]. The app reads the picture only during this call.
     *
     * @throws IOException when the picture cannot be read or is not a picture.
     * @throws SecurityException when the app cannot read the picture any more.
     */
    fun encode(uri: Uri, out: OutputStream) {
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
            val (width, height) = PhotoFiles.targetSize(info.size.width, info.size.height)
            decoder.setTargetSize(width, height)
            // A bitmap in memory, not in the graphics memory, so that the app can encode it.
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
        }
        // JPEG has no transparency. A transparent part becomes white, not black.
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

/**
 * Decodes the product photos for the screens, off the main thread, at the size that a screen shows, and keeps them in
 * a small cache in memory. A photo is a JPEG of the app of not more than 1024 pixels on the phone, so a decode with a
 * sample size is enough. The app needs no library to load images.
 */
class PhotoLoader(private val io: CoroutineDispatcher = Dispatchers.IO) {
    /** The cache, in kilobytes: an eighth of the memory of the app. */
    private val cache = object : LruCache<String, ImageBitmap>((Runtime.getRuntime().maxMemory() / 1024 / 8).toInt()) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.asAndroidBitmap().allocationByteCount / 1024
    }

    /** The decoded photo for a box of [width] x [height] pixels, when it is in the cache. It does not read the disk. */
    fun cached(photo: ProductPhoto, width: Int, height: Int): ImageBitmap? = cache.get(key(photo, width, height))

    /** The photo for a box of [width] x [height] pixels. The result is null when the file cannot be read. */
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
            // Sends the bitmap to the graphics memory now, and not during the first frame that draws it.
            bitmap.prepareToDraw()
            bitmap.asImageBitmap().also { cache.put(key, it) }
        }
    }

    private fun key(photo: ProductPhoto, width: Int, height: Int) = "${photo.path}@${width}x$height"
}
