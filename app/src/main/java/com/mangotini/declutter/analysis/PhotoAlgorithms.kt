package com.mangotini.declutter.analysis

import com.mangotini.declutter.data.ImageAnalysisDefaults
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt

data class ImageFeatures(
    val pHash: Long,
    val sharpness: Double,
)

/**
 * Pure, phone-local photo checks. The input is an ARGB pixel array of a preview image
 * whose longest side is at most 256 pixels. No pixels or metadata leave the phone.
 */
object ImageAnalyzer {
    private const val HASH_SIZE = 32
    private const val HASH_LOW = 8

    private val cosineTable: Array<DoubleArray> = Array(HASH_SIZE) { k ->
        DoubleArray(HASH_SIZE) { x ->
            cos((2.0 * x + 1.0) * k * PI / (2.0 * HASH_SIZE))
        }
    }

    fun analyze(pixels: IntArray, width: Int, height: Int): ImageFeatures {
        require(pixels.size >= width * height) { "Pixel array is smaller than the image" }
        require(width > 0 && height > 0) { "Image has no pixels" }
        return ImageFeatures(
            pHash = perceptualHash(pixels, width, height),
            sharpness = sharpness(pixels, width, height),
        )
    }

    /** 63-bit DCT perceptual hash. Identical pixels give the same hash. */
    fun perceptualHash(pixels: IntArray, width: Int, height: Int): Long {
        val gray = resampleGray(pixels, width, height, HASH_SIZE, HASH_SIZE)

        // Separable DCT-II: rows first, then columns, keeping only the low frequencies.
        val rows = Array(HASH_SIZE) { y ->
            DoubleArray(HASH_LOW) { u ->
                var sum = 0.0
                for (x in 0 until HASH_SIZE) sum += gray[y * HASH_SIZE + x] * cosineTable[u][x]
                sum
            }
        }
        val coefficients = ArrayList<Double>(HASH_LOW * HASH_LOW)
        for (v in 0 until HASH_LOW) {
            for (u in 0 until HASH_LOW) {
                if (u == 0 && v == 0) continue // DC value only describes brightness.
                var sum = 0.0
                for (y in 0 until HASH_SIZE) sum += rows[y][u] * cosineTable[v][y]
                coefficients.add(sum)
            }
        }
        val sorted = coefficients.sorted()
        val median = sorted[sorted.size / 2]
        var hash = 0L
        for (i in coefficients.indices) {
            if (coefficients[i] > median) hash = hash or (1L shl i)
        }
        return hash
    }

    /**
     * Variance of the Laplacian over the preview. The decoder always fits the preview
     * into the same 256-pixel envelope, so this score does not depend on camera resolution.
     */
    fun sharpness(pixels: IntArray, width: Int, height: Int): Double {
        if (width < 3 || height < 3) return 0.0
        val gray = DoubleArray(width * height)
        for (i in gray.indices) gray[i] = luminance(pixels[i]).toDouble()
        var sum = 0.0
        var sumSq = 0.0
        var count = 0
        for (y in 1 until height - 1) {
            val row = y * width
            for (x in 1 until width - 1) {
                val i = row + x
                val lap = 4.0 * gray[i] - gray[i - 1] - gray[i + 1] - gray[i - width] - gray[i + width]
                sum += lap
                sumSq += lap * lap
                count++
            }
        }
        if (count == 0) return 0.0
        val mean = sum / count
        return (sumSq / count - mean * mean).coerceAtLeast(0.0)
    }

    fun hammingDistance(a: Long, b: Long): Int = java.lang.Long.bitCount(a xor b)

    private fun luminance(argb: Int): Int {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return (0.299 * r + 0.587 * g + 0.114 * b).roundToInt()
    }

    private fun resampleGray(pixels: IntArray, width: Int, height: Int, outW: Int, outH: Int): DoubleArray {
        val out = DoubleArray(outW * outH)
        for (oy in 0 until outH) {
            val sy = ((oy + 0.5) * height / outH - 0.5).coerceIn(0.0, (height - 1).toDouble())
            val y0 = sy.toInt()
            val y1 = minOf(y0 + 1, height - 1)
            val fy = sy - y0
            for (ox in 0 until outW) {
                val sx = ((ox + 0.5) * width / outW - 0.5).coerceIn(0.0, (width - 1).toDouble())
                val x0 = sx.toInt()
                val x1 = minOf(x0 + 1, width - 1)
                val fx = sx - x0
                val top = luminance(pixels[y0 * width + x0]) * (1 - fx) + luminance(pixels[y0 * width + x1]) * fx
                val bottom = luminance(pixels[y1 * width + x0]) * (1 - fx) + luminance(pixels[y1 * width + x1]) * fx
                out[oy * outW + ox] = top * (1 - fy) + bottom * fy
            }
        }
        return out
    }
}

object PhotoKinds {
    private val chatMarkers = listOf(
        "whatsapp", "telegram", "messenger", "signal", "snapchat", "viber",
        "wechat", "kakaotalk", "discord", "line",
    )

    fun normalizePath(path: String): String = path.replace('\\', '/').lowercase()

    fun isScreenshot(relativePath: String, displayName: String): Boolean {
        val path = normalizePath(relativePath)
        val name = displayName.lowercase()
        return path.contains("screenshot") || path.contains("screen_shot") ||
            (name.startsWith("screenshot") && (path.contains("dcim") || path.contains("pictures")))
    }

    fun isChatImage(relativePath: String, displayName: String): Boolean {
        if (isScreenshot(relativePath, displayName)) return false
        val segments = normalizePath(relativePath).split('/').filter { it.isNotBlank() }
        return segments.any { segment -> chatMarkers.any { marker -> segment == marker || segment.contains(marker) } }
    }

    fun isInScreenshotSection(relativePath: String, displayName: String): Boolean =
        isScreenshot(relativePath, displayName) || isChatImage(relativePath, displayName)
}

data class MonthRange(val month: YearMonth, val startMs: Long, val endMs: Long) {
    operator fun contains(timeMs: Long): Boolean = timeMs >= startMs && timeMs < endMs
}

object ReviewCalendar {
    fun previousMonth(now: ZonedDateTime): YearMonth = YearMonth.from(now).minusMonths(1)

    fun monthRange(month: YearMonth, zone: ZoneId): MonthRange {
        val start = month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val end = month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return MonthRange(month, start, end)
    }

    /** Next reminder at 09:00 local time on the chosen day, strictly after [now]. */
    fun nextReminderAt(now: ZonedDateTime, dayOfMonth: Int): ZonedDateTime {
        val day = dayOfMonth.coerceIn(1, 28)
        val atNine = LocalTime.of(9, 0)
        val thisMonth = ZonedDateTime.of(now.toLocalDate().withDayOfMonth(day), atNine, now.zone)
        return if (thisMonth > now) thisMonth else {
            ZonedDateTime.of(now.toLocalDate().plusMonths(1).withDayOfMonth(day), atNine, now.zone)
        }
    }

    fun targetMonthForReminder(now: ZonedDateTime): YearMonth = YearMonth.from(now).minusMonths(1)

    fun monthStartMs(month: YearMonth, zone: ZoneId): Long =
        month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()

    fun monthsBetween(from: YearMonth, to: YearMonth): Long = ChronoUnit.MONTHS.between(from, to)

    fun localDateOf(ms: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()

    fun dayOfWeek(month: YearMonth, day: Int): DayOfWeek = month.atDay(day).dayOfWeek
}

object SizeFormat {
    fun format(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return "${formatOne(kb)} KB"
        val mb = kb / 1024.0
        if (mb < 1024) return "${formatOne(mb)} MB"
        val gb = mb / 1024.0
        return "${formatOne(gb)} GB"
    }

    private fun formatOne(value: Double): String {
        val rounded = (value * 10).roundToInt() / 10.0
        return if (abs(rounded - rounded.toLong()) < 0.05) rounded.toLong().toString() else rounded.toString()
    }
}
