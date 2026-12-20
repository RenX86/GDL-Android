package com.renx86.gdlapp.util

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import java.io.File
import java.io.FileOutputStream

object WebPConverter {

    /** WebP's hard limit per axis. */
    private const val MAX_WEBP_DIMENSION = 16383

    /** Cap on decoded pixels (guards against OutOfMemoryError on huge images). */
    private const val MAX_DECODE_PIXELS = 32_000_000L

    /**
     * Converts a given image file (JPG, PNG) to WebP.
     * Replaces the original file with the new .webp file on success unless keepOriginal is true.
     * The original is NEVER deleted unless a non-empty WebP was written successfully.
     *
     * @param imageFile The input file
     * @param quality The compression quality (0-100); 100 means lossless on Android 11+
     * @param keepOriginal If true, do not delete the original file
     * @return The new WebP file, or the original file if conversion fails or isn't supported.
     */
    fun convertFileToWebp(imageFile: File, quality: Int, keepOriginal: Boolean = false): File {
        val ext = imageFile.extension.lowercase()
        // We only convert jpg/jpeg/png natively via Bitmap. Skip videos/gifs to avoid crashes.
        if (ext !in listOf("jpg", "jpeg", "png")) {
            return imageFile
        }

        val outName = imageFile.nameWithoutExtension + ".webp"
        val outWebpFile = File(imageFile.parentFile, outName)
        val tmpFile = File(imageFile.parentFile, "$outName.tmp")

        try {
            // Read dimensions without allocating pixel memory
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(imageFile.absolutePath, boundsOpts)
            if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) {
                return imageFile
            }

            val sampleSize = computeSampleSize(boundsOpts.outWidth, boundsOpts.outHeight)

            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            var bitmap = BitmapFactory.decodeFile(imageFile.absolutePath, decodeOpts)
                ?: return imageFile // Failed to decode

            // Read EXIF from source before any modification
            val srcExif = try {
                ExifInterface(imageFile.absolutePath)
            } catch (_: Exception) {
                null
            }

            try {
                // Apply full EXIF orientation transform (rotations and flips)
                if (srcExif != null) {
                    val orientation = srcExif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
                    val matrix = Matrix()
                    val needsTransform = when (orientation) {
                        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> { matrix.postScale(-1f, 1f); true }
                        ExifInterface.ORIENTATION_ROTATE_180 -> { matrix.postRotate(180f); true }
                        ExifInterface.ORIENTATION_FLIP_VERTICAL -> { matrix.postScale(1f, -1f); true }
                        ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.postRotate(90f); matrix.postScale(-1f, 1f); true }
                        ExifInterface.ORIENTATION_ROTATE_90 -> { matrix.postRotate(90f); true }
                        ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.postRotate(270f); matrix.postScale(-1f, 1f); true }
                        ExifInterface.ORIENTATION_ROTATE_270 -> { matrix.postRotate(270f); true }
                        else -> false
                    }
                    if (needsTransform) {
                        val transformed = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
                        if (transformed != bitmap) {
                            bitmap.recycle()
                            bitmap = transformed
                        }
                    }
                }

                @Suppress("DEPRECATION")
                val format = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                    if (quality >= 100) Bitmap.CompressFormat.WEBP_LOSSLESS else Bitmap.CompressFormat.WEBP_LOSSY
                } else {
                    Bitmap.CompressFormat.WEBP
                }

                val ok = FileOutputStream(tmpFile).use { out ->
                    bitmap.compress(format, quality.coerceIn(0, 100), out)
                }
                if (!ok || !tmpFile.exists() || tmpFile.length() <= 0L) {
                    tmpFile.delete()
                    return imageFile
                }
            } finally {
                if (!bitmap.isRecycled) bitmap.recycle()
            }

            if (outWebpFile.exists()) outWebpFile.delete()
            if (!tmpFile.renameTo(outWebpFile)) {
                tmpFile.copyTo(outWebpFile, overwrite = true)
                tmpFile.delete()
            }

            if (outWebpFile.exists() && outWebpFile.length() > 0) {
                // Copy metadata to the newly generated WebP file
                if (srcExif != null) {
                    try {
                        val dstExif = ExifInterface(outWebpFile.absolutePath)
                        val tags = listOf(
                            ExifInterface.TAG_DATETIME,
                            ExifInterface.TAG_MAKE,
                            ExifInterface.TAG_MODEL,
                            ExifInterface.TAG_GPS_LATITUDE,
                            ExifInterface.TAG_GPS_LONGITUDE,
                            ExifInterface.TAG_GPS_LATITUDE_REF,
                            ExifInterface.TAG_GPS_LONGITUDE_REF
                        )
                        for (tag in tags) {
                            srcExif.getAttribute(tag)?.let { dstExif.setAttribute(tag, it) }
                        }
                        // Orientation is now normalized in pixels
                        dstExif.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
                        dstExif.saveAttributes()
                    } catch (_: Exception) {
                        /* Best-effort EXIF preservation */
                    }
                }

                if (!keepOriginal) {
                    imageFile.delete()
                }
                return outWebpFile
            }
        } catch (e: OutOfMemoryError) {
            e.printStackTrace()
        } catch (e: Exception) {
            e.printStackTrace()
        }

        // Failure: leave the original untouched and clean up partial output
        tmpFile.delete()
        if (outWebpFile.exists() && outWebpFile.length() == 0L) outWebpFile.delete()
        return imageFile
    }

    /** Power-of-two downsample factor using ceiling division so decoded dimensions stay within WebP limits. */
    internal fun computeSampleSize(width: Int, height: Int): Int {
        var sample = 1
        while (true) {
            val scaledW = (width + sample - 1) / sample
            val scaledH = (height + sample - 1) / sample
            if (scaledW <= MAX_WEBP_DIMENSION &&
                scaledH <= MAX_WEBP_DIMENSION &&
                scaledW.toLong() * scaledH.toLong() <= MAX_DECODE_PIXELS
            ) {
                break
            }
            sample *= 2
        }
        return sample
    }
}
