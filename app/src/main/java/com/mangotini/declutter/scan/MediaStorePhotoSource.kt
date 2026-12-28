package com.mangotini.declutter.scan

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import com.mangotini.declutter.analysis.PhotoKinds
import com.mangotini.declutter.data.ImageAnalysisDefaults
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class MediaPhoto(
    val mediaId: Long,
    val uri: Uri,
    val displayName: String,
    val relativePath: String,
    val dateTakenMs: Long,
    val dateModifiedMs: Long,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
)

/** Reads the phone's local image list through MediaStore. It never contacts a network. */
class MediaStorePhotoSource(private val context: Context) {

    suspend fun queryAll(): List<MediaPhoto> = withContext(Dispatchers.IO) {
        val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) MediaStore.Images.Media.RELATIVE_PATH else MediaStore.Images.Media.DATA,
            MediaStore.Images.Media.DATE_TAKEN,
            MediaStore.Images.Media.DATE_MODIFIED,
            MediaStore.Images.Media.SIZE,
            MediaStore.Images.Media.WIDTH,
            MediaStore.Images.Media.HEIGHT,
        )
        val selection = buildString {
            append("${MediaStore.Images.Media.SIZE} > 0")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                append(" AND ${MediaStore.Images.Media.IS_PENDING} = 0")
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                append(" AND ${MediaStore.Images.Media.IS_TRASHED} = 0")
            }
        }
        val result = ArrayList<MediaPhoto>()
        context.contentResolver.query(
            collection,
            projection,
            selection,
            null,
            "${MediaStore.Images.Media.DATE_TAKEN} DESC, ${MediaStore.Images.Media._ID} DESC",
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
            val pathCol = cursor.getColumnIndex(projection[2])
            val takenCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_TAKEN)
            val modifiedCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_MODIFIED)
            val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
            val widthCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.WIDTH)
            val heightCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.HEIGHT)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val modifiedSeconds = cursor.getLong(modifiedCol)
                val modifiedMs = if (modifiedSeconds > 0) modifiedSeconds * 1000L else 0L
                val taken = if (cursor.isNull(takenCol)) 0L else cursor.getLong(takenCol)
                val path = if (cursor.isNull(pathCol)) "" else cursor.getString(pathCol).orEmpty()
                result.add(
                    MediaPhoto(
                        mediaId = id,
                        uri = ContentUris.withAppendedId(collection, id),
                        displayName = cursor.getString(nameCol)?.takeIf { it.isNotBlank() } ?: "Photo",
                        relativePath = path,
                        dateTakenMs = if (taken > 0L) taken else modifiedMs,
                        dateModifiedMs = modifiedMs,
                        sizeBytes = cursor.getLong(sizeCol),
                        width = cursor.getInt(widthCol),
                        height = cursor.getInt(heightCol),
                    ),
                )
            }
        }
        result
    }
}

/** Decodes a small, software-backed preview for on-phone checks. */
object PreviewDecoder {
    fun decodePreview(context: Context, uri: Uri, maxSize: Int = ImageAnalysisDefaults.PREVIEW_MAX_SIZE): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val thumb = context.contentResolver.loadThumbnail(uri, Size(maxSize, maxSize), null)
                if (thumb != null) {
                    val software = makeSoftware(thumb)
                    if (software.width <= maxSize && software.height <= maxSize) return software
                    val scaled = scaleToFit(software, maxSize)
                    if (scaled !== software) software.recycle()
                    return scaled
                }
            } catch (_: Exception) {
                // Fall through to a direct decode.
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return try {
                val source = ImageDecoder.createSource(context.contentResolver, uri)
                val decoded = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val w = info.size.width
                    val h = info.size.height
                    val scale = maxSize.toFloat() / max(w, h).toFloat()
                    if (scale < 1f) {
                        decoder.setTargetSize(
                            max(1, (w * scale).roundToInt()),
                            max(1, (h * scale).roundToInt()),
                        )
                    } else {
                        decoder.setTargetSize(w, h)
                    }
                }
                makeSoftware(decoded)
            } catch (_: Exception) {
                decodeWithBitmapFactory(context, uri, maxSize)
            } catch (_: OutOfMemoryError) {
                null
            }
        }
        return decodeWithBitmapFactory(context, uri, maxSize)
    }

    private fun decodeWithBitmapFactory(context: Context, uri: Uri, maxSize: Int): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            val longest = max(bounds.outWidth, bounds.outHeight)
            if (longest <= 0) return null
            var sample = 1
            while (longest / (sample * 2) >= maxSize) sample *= 2
            val options = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val bitmap = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, options)
            } ?: return null
            if (max(bitmap.width, bitmap.height) > maxSize) scaleToFit(bitmap, maxSize) else bitmap
        } catch (_: Exception) {
            null
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    private fun makeSoftware(bitmap: Bitmap): Bitmap {
        if (bitmap.config == Bitmap.Config.HARDWARE) {
            return bitmap.copy(Bitmap.Config.ARGB_8888, false)
        }
        return if (bitmap.config == Bitmap.Config.ARGB_8888) bitmap else {
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
        }
    }

    private fun scaleToFit(bitmap: Bitmap, maxSize: Int): Bitmap {
        val scale = maxSize.toFloat() / max(bitmap.width, bitmap.height).toFloat()
        val w = max(1, (bitmap.width * scale).roundToInt())
        val h = max(1, (bitmap.height * scale).roundToInt())
        return Bitmap.createScaledBitmap(bitmap, w, h, true)
    }

    fun previewKey(uri: Uri, maxSize: Int): String = "$uri@$maxSize"
}
