package com.travelogue.app.data.sync

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.os.Build
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Shrinks a photo for upload: at most [MAX_EDGE] px on the long edge, WebP, about 150–300 KB.
 * The phone keeps its own copy as it is; only the uploaded copy is made smaller.
 */
object ImageOptimizer {
    const val MAX_EDGE = 1600
    private const val TARGET_MAX_BYTES = 300 * 1024
    private val QUALITIES = intArrayOf(82, 74, 66, 58, 50, 42)

    /** WebP bytes, or null if the file is not an image Android can decode. */
    fun toWebp(file: File): ByteArray? {
        val bitmap = decode(file) ?: return null
        try {
            var best: ByteArray? = null
            for (q in QUALITIES) {
                val bytes = encode(bitmap, q)
                best = bytes
                if (bytes.size <= TARGET_MAX_BYTES) break
            }
            return best
        } finally {
            bitmap.recycle()
        }
    }

    private fun encode(bitmap: Bitmap, quality: Int): ByteArray {
        val out = ByteArrayOutputStream(256 * 1024)
        @Suppress("DEPRECATION")
        val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
        bitmap.compress(format, quality, out)
        return out.toByteArray()
    }

    private fun decode(file: File): Bitmap? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            // ImageDecoder applies the EXIF rotation of camera photos itself.
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
                val w = info.size.width
                val h = info.size.height
                val long = maxOf(w, h)
                if (long > MAX_EDGE) {
                    val s = MAX_EDGE.toFloat() / long
                    decoder.setTargetSize((w * s).toInt().coerceAtLeast(1), (h * s).toInt().coerceAtLeast(1))
                }
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            if (bounds.outWidth <= 0) return null
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_EDGE) sample *= 2
            val raw = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
            val long = maxOf(raw.width, raw.height)
            val scale = if (long > MAX_EDGE) MAX_EDGE.toFloat() / long else 1f
            val m = Matrix().apply {
                postScale(scale, scale)
                postRotate(exifRotation(file))
            }
            if (scale == 1f && m.isIdentity) raw else Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true).also { if (it !== raw) raw.recycle() }
        }
    }.getOrNull()

    private fun exifRotation(file: File): Float = runCatching {
        when (ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
    }.getOrDefault(0f)
}
