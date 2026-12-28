package com.mangotini.declutter.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "photos")
data class PhotoEntity(
    @PrimaryKey val mediaId: Long,
    val uri: String,
    val displayName: String,
    val relativePath: String,
    val dateTakenMs: Long,
    val dateModifiedMs: Long,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val pHash: Long? = null,
    val sharpness: Double? = null,
    val analyzerVersion: Int = 0,
    val isScreenshot: Boolean = false,
    val isChatImage: Boolean = false,
    val analysisError: String? = null,
) {
    val pixels: Long get() = width.toLong() * height.toLong()
    val isAnalyzable: Boolean get() = pHash != null && sharpness != null && analysisError == null
    val isLikelyBlurry: Boolean get() = isAnalyzable && sharpness!! < ImageAnalysisDefaults.BLURRY_THRESHOLD
}

enum class Decision(val stored: String) {
    DELETE("delete"),
    KEEP("keep");

    companion object {
        fun fromStored(value: String): Decision? = entries.firstOrNull { it.stored == value }
    }
}

@Entity(
    tableName = "marks",
    foreignKeys = [
        ForeignKey(
            entity = PhotoEntity::class,
            parentColumns = ["mediaId"],
            childColumns = ["mediaId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("mediaId")],
)
data class MarkEntity(
    @PrimaryKey val mediaId: Long,
    val decision: String,
)

data class AppSettings(
    val reminderEnabled: Boolean = false,
    val reminderDay: Int = 1,
    val lastUpdateCheckAt: Long = 0L,
    val lastScanCompletedAt: Long = 0L,
    val lastScanMode: String = "",
)

object ImageAnalysisDefaults {
    const val ANALYZER_VERSION = 1
    const val PREVIEW_MAX_SIZE = 256
    const val BLURRY_THRESHOLD = 80.0
    const val NEAR_DUPLICATE_MAX_DISTANCE = 10
    const val BURST_GAP_MS = 3_000L
}
