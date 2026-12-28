package com.mangotini.declutter.scan

import android.content.Context
import android.graphics.Bitmap
import com.mangotini.declutter.analysis.ImageAnalyzer
import com.mangotini.declutter.analysis.PhotoKinds
import com.mangotini.declutter.data.AppDatabase
import com.mangotini.declutter.data.ImageAnalysisDefaults
import com.mangotini.declutter.data.PhotoEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/**
 * Builds the local Room cache. Heavy work runs off the main thread and saves in small
 * batches, so Cancel keeps finished work and a later scan can continue quickly.
 */
class PhotoScanner(
    private val context: Context,
    private val database: AppDatabase,
    private val source: MediaStorePhotoSource = MediaStorePhotoSource(context),
) {
    data class ScanProgress(val checked: Int, val total: Int)

    suspend fun scan(onProgress: (ScanProgress) -> Unit) {
        val media = source.queryAll()
        val existing = database.photoDao().getAll().associateBy { it.mediaId }

        withContext(Dispatchers.IO) {
            if (media.isEmpty()) {
                database.photoDao().deleteAll()
            } else {
                database.photoDao().deleteNotIn(media.map { it.mediaId })
            }
        }

        val candidates = media.filter { item ->
            val cached = existing[item.mediaId]
            cached == null ||
                cached.dateModifiedMs != item.dateModifiedMs ||
                cached.sizeBytes != item.sizeBytes ||
                cached.width != item.width ||
                cached.height != item.height ||
                cached.analyzerVersion != ImageAnalysisDefaults.ANALYZER_VERSION
        }
        val alreadyDone = media.size - candidates.size
        onProgress(ScanProgress(alreadyDone, media.size))

        var done = alreadyDone
        val batch = ArrayList<PhotoEntity>(BATCH_SIZE)
        for (item in candidates) {
            coroutineContext.ensureActive()
            val entity = analyze(item)
            batch.add(entity)
            done++
            if (batch.size >= BATCH_SIZE) {
                flush(batch)
                onProgress(ScanProgress(done, media.size))
            }
        }
        if (batch.isNotEmpty()) flush(batch)
        onProgress(ScanProgress(media.size, media.size))
    }

    private suspend fun flush(batch: MutableList<PhotoEntity>) {
        withContext(Dispatchers.IO) {
            database.photoDao().upsertAll(batch.toList())
        }
        batch.clear()
    }

    private fun analyze(item: MediaPhoto): PhotoEntity {
        val screenshot = PhotoKinds.isScreenshot(item.relativePath, item.displayName)
        val chat = PhotoKinds.isChatImage(item.relativePath, item.displayName)
        var bitmap: Bitmap? = null
        return try {
            bitmap = PreviewDecoder.decodePreview(context, item.uri, ImageAnalysisDefaults.PREVIEW_MAX_SIZE)
            if (bitmap == null) {
                baseEntity(item, screenshot, chat).copy(
                    analyzerVersion = ImageAnalysisDefaults.ANALYZER_VERSION,
                    analysisError = "Could not read this photo",
                )
            } else {
                val w = bitmap.width
                val h = bitmap.height
                val pixels = IntArray(w * h)
                bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
                val features = ImageAnalyzer.analyze(pixels, w, h)
                baseEntity(item, screenshot, chat).copy(
                    pHash = features.pHash,
                    sharpness = features.sharpness,
                    analyzerVersion = ImageAnalysisDefaults.ANALYZER_VERSION,
                )
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: OutOfMemoryError) {
            baseEntity(item, screenshot, chat).copy(
                analyzerVersion = ImageAnalysisDefaults.ANALYZER_VERSION,
                analysisError = "Not enough memory to check this photo",
            )
        } catch (error: Exception) {
            baseEntity(item, screenshot, chat).copy(
                analyzerVersion = ImageAnalysisDefaults.ANALYZER_VERSION,
                analysisError = "Could not check this photo",
            )
        } finally {
            bitmap?.recycle()
        }
    }

    private fun baseEntity(item: MediaPhoto, screenshot: Boolean, chat: Boolean) = PhotoEntity(
        mediaId = item.mediaId,
        uri = item.uri.toString(),
        displayName = item.displayName,
        relativePath = item.relativePath,
        dateTakenMs = item.dateTakenMs,
        dateModifiedMs = item.dateModifiedMs,
        sizeBytes = item.sizeBytes,
        width = item.width,
        height = item.height,
        isScreenshot = screenshot,
        isChatImage = chat,
    )

    companion object {
        private const val BATCH_SIZE = 24
    }
}
