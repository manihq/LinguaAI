package com.manihq.linguaai.data.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import com.manihq.linguaai.di.DefaultDispatcher
import com.manihq.linguaai.di.IoDispatcher
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Reads a picked photo and shrinks it before upload: a phone photo is often 4000 px and 5+ MB,
 * but text stays perfectly readable at [MAX_EDGE_PX]. Re-encoding as JPEG also strips EXIF
 * metadata (location, device) from what leaves the phone, and turns HEIC or other formats the
 * backend doesn't accept into JPEG.
 *
 * Decoding runs on IO (it reads the file); JPEG encoding is CPU work and runs on Default.
 */
@Singleton
class AndroidImageReader @Inject constructor(
    @ApplicationContext private val context: Context,
    @IoDispatcher private val io: CoroutineDispatcher,
    @DefaultDispatcher private val default: CoroutineDispatcher,
) : ImageReader {

    override suspend fun read(uri: String): PreparedImage {
        val bitmap = withContext(io) { decodeScaled(context, Uri.parse(uri), MAX_EDGE_PX) }
        try {
            coroutineContext.ensureActive()
            return withContext(default) { encode(bitmap) }
        } finally {
            bitmap.recycle()
        }
    }

    private suspend fun encode(bitmap: Bitmap): PreparedImage {
        val out = ByteArrayOutputStream()
        for (quality in JPEG_QUALITIES) {
            coroutineContext.ensureActive()
            out.reset()
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
            if (out.size() <= MAX_UPLOAD_BYTES) return PreparedImage(out.toByteArray(), "image/jpeg")
        }
        throw ImageReadException("Image is still ${out.size()} bytes at the lowest quality")
    }

    companion object {
        /** Long edge in pixels sent to the backend. Enough for small print; far smaller than a camera photo. */
        const val MAX_EDGE_PX = 2048
        /** Below the backend's default MAX_IMAGE_BYTES (5 MB). */
        const val MAX_UPLOAD_BYTES = 4_000_000
        private val JPEG_QUALITIES = intArrayOf(88, 75, 60)
    }
}

/**
 * Decodes [uri] so that its longer edge is at most [maxEdgePx], without ever holding the
 * full-resolution bitmap in memory. Rotation from EXIF is applied on Android 9+ (ImageDecoder).
 * Blocking: call on the IO dispatcher.
 */
internal fun decodeScaled(context: Context, uri: Uri, maxEdgePx: Int): Bitmap = try {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val (width, height) = info.size.width to info.size.height
            val scale = maxEdgePx.toFloat() / max(width, height)
            if (scale < 1f) decoder.setTargetSize((width * scale).roundToInt().coerceAtLeast(1), (height * scale).roundToInt().coerceAtLeast(1))
            // Software bitmaps can be compressed and recycled; hardware ones can't be read back cheaply.
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    } else {
        decodeScaledLegacy(context, uri, maxEdgePx)
    }
} catch (e: ImageReadException) {
    throw e
} catch (e: Exception) {
    // IOException, SecurityException (permission gone), ImageDecoder.DecodeException, ...
    throw ImageReadException("Could not decode image", e)
} catch (e: OutOfMemoryError) {
    throw ImageReadException("Image too large to decode", e)
}

private fun decodeScaledLegacy(context: Context, uri: Uri, maxEdgePx: Int): Bitmap {
    val resolver = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: throw ImageReadException("Cannot open image")
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw ImageReadException("Not an image")

    // Power-of-two subsampling first (cheap, done by the decoder), then an exact scale.
    var sample = 1
    while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxEdgePx) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    val decoded = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        ?: throw ImageReadException("Not an image")
    val scale = maxEdgePx.toFloat() / max(decoded.width, decoded.height)
    if (scale >= 1f) return decoded
    val scaled = Bitmap.createScaledBitmap(decoded, (decoded.width * scale).roundToInt(), (decoded.height * scale).roundToInt(), true)
    if (scaled !== decoded) decoded.recycle()
    return scaled
}
