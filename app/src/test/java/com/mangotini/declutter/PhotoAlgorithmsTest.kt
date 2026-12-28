package com.mangotini.declutter

import com.mangotini.declutter.analysis.ImageAnalyzer
import com.mangotini.declutter.analysis.PhotoKinds
import com.mangotini.declutter.analysis.ReviewCalendar
import com.mangotini.declutter.analysis.SizeFormat
import com.mangotini.declutter.data.ImageAnalysisDefaults
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlin.math.abs

class PhotoAlgorithmsTest {
    private val width = 256
    private val height = 192

    private fun gray(argb: Int) = (argb shr 16) and 0xFF

    private fun checkerboard(w: Int = width, h: Int = height, block: Int = 6, invert: Boolean = false): IntArray {
        val pixels = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val on = ((x / block + y / block) % 2 == 0) xor invert
                val v = if (on) 245 else 15
                pixels[y * w + x] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
            }
        }
        return pixels
    }

    private fun photoLike(w: Int = width, h: Int = height, variant: Int = 0): IntArray {
        val pixels = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val nx = x.toDouble() / w
                val ny = y.toDouble() / h
                val value = when (variant) {
                    0 -> {
                        var v = 170.0 * nx + 40.0
                        if ((x - 80) * (x - 80) + (y - 70) * (y - 70) < 55 * 55) v = 235.0
                        if (abs(y - 150 - (x - 30) * 0.25) < 12) v = 45.0
                        v += 22 * kotlin.math.sin(x / 9.0) * kotlin.math.cos(y / 11.0)
                        v
                    }
                    1 -> {
                        var v = 180.0 * ny + 35.0
                        if (abs(x - 140 - (y - 40) * 0.4) < 18) v = 240.0
                        if ((x - 190) * (x - 190) + (y - 130) * (y - 130) < 42 * 42) v = 30.0
                        v += 18 * kotlin.math.cos(x / 7.0 + y / 13.0)
                        v
                    }
                    else -> {
                        val stripe = if ((x / 19 + y / 23) % 2 == 0) 210.0 else 50.0
                        (stripe + 25 * kotlin.math.sin(y / 5.0)).coerceIn(0.0, 255.0)
                    }
                }.coerceIn(0.0, 255.0).toInt()
                pixels[y * w + x] = (0xFF shl 24) or (value shl 16) or (value shl 8) or value
            }
        }
        return pixels
    }

    private fun blurred(source: IntArray, w: Int = width, h: Int = height, radius: Int = 9, passes: Int = 2): IntArray {
        var current = source.copyOf()
        repeat(passes) {
            val next = IntArray(current.size)
            for (y in 0 until h) {
                for (x in 0 until w) {
                    var sum = 0
                    var count = 0
                    for (dy in -radius..radius) {
                        for (dx in -radius..radius) {
                            val xx = (x + dx).coerceIn(0, w - 1)
                            val yy = (y + dy).coerceIn(0, h - 1)
                            sum += gray(current[yy * w + xx])
                            count++
                        }
                    }
                    val v = sum / count
                    next[y * w + x] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
                }
            }
            current = next
        }
        return current
    }

    @Test
    fun identicalPixelsHaveIdenticalHashAndZeroDistance() {
        val a = photoLike()
        val b = photoLike()
        val hashA = ImageAnalyzer.perceptualHash(a, width, height)
        val hashB = ImageAnalyzer.perceptualHash(b, width, height)
        assertEquals(hashA, hashB)
        assertEquals(0, ImageAnalyzer.hammingDistance(hashA, hashB))
    }

    @Test
    fun nearCopyStaysCloseAndDifferentPhotoIsFar() {
        val base = photoLike(variant = 0)
        val brighter = IntArray(base.size) { i ->
            val v = (gray(base[i]) + 12).coerceAtMost(255)
            (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        val other = photoLike(variant = 1)
        val baseHash = ImageAnalyzer.perceptualHash(base, width, height)
        val brighterHash = ImageAnalyzer.perceptualHash(brighter, width, height)
        val otherHash = ImageAnalyzer.perceptualHash(other, width, height)
        val nearDistance = ImageAnalyzer.hammingDistance(baseHash, brighterHash)
        val farDistance = ImageAnalyzer.hammingDistance(baseHash, otherHash)
        assertTrue("near copy distance was $nearDistance", nearDistance <= ImageAnalysisDefaults.NEAR_DUPLICATE_MAX_DISTANCE)
        assertTrue("different photo distance was $farDistance", farDistance > ImageAnalysisDefaults.NEAR_DUPLICATE_MAX_DISTANCE)
    }

    @Test
    fun sharpImageScoresMuchHigherThanBlurredCopy() {
        val sharpPixels = checkerboard()
        val softPixels = blurred(sharpPixels)
        val sharp = ImageAnalyzer.sharpness(sharpPixels, width, height)
        val soft = ImageAnalyzer.sharpness(softPixels, width, height)
        assertTrue("sharp=$sharp soft=$soft", sharp > soft * 5)
        assertTrue("sharp=$sharp should be above the likely-blurry threshold", sharp > ImageAnalysisDefaults.BLURRY_THRESHOLD)
        assertTrue("soft=$soft should be below the likely-blurry threshold", soft < ImageAnalysisDefaults.BLURRY_THRESHOLD)
    }

    @Test
    fun flatImageHasNoSharpness() {
        val flat = IntArray(width * height) { 0xFF808080.toInt() }
        assertEquals(0.0, ImageAnalyzer.sharpness(flat, width, height), 0.001)
    }

    @Test
    fun screenshotAndChatPathsAreRecognized() {
        assertTrue(PhotoKinds.isScreenshot("DCIM/Screenshots/", "Screenshot_20261227-101010.jpg"))
        assertTrue(PhotoKinds.isScreenshot("Pictures/Screenshots/", "shot.png"))
        assertFalse(PhotoKinds.isScreenshot("DCIM/Camera/", "holiday.jpg"))
        assertTrue(PhotoKinds.isChatImage("Pictures/Telegram/", "photo_1.jpg"))
        assertTrue(PhotoKinds.isChatImage("Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/", "IMG-1.jpg"))
        assertFalse(PhotoKinds.isChatImage("Pictures/Telegram/", "Screenshot_1.png"))
        assertTrue(PhotoKinds.isInScreenshotSection("DCIM/Screenshots/", "x.png"))
        assertTrue(PhotoKinds.isInScreenshotSection("Pictures/Messenger/", "x.jpg"))
        assertFalse(PhotoKinds.isInScreenshotSection("DCIM/Camera/", "IMG_0001.jpg"))
    }

    @Test
    fun previousMonthWorksAcrossNewYearAndTimeZones() {
        val utc = ZoneOffset.UTC
        val jan15 = ZonedDateTime.of(2027, 1, 15, 10, 0, 0, 0, utc)
        assertEquals(YearMonth.of(2026, 12), ReviewCalendar.previousMonth(jan15))
        val range = ReviewCalendar.monthRange(YearMonth.of(2026, 12), utc)
        assertEquals(ZonedDateTime.of(2026, 12, 1, 0, 0, 0, 0, utc).toInstant().toEpochMilli(), range.startMs)
        assertEquals(ZonedDateTime.of(2027, 1, 1, 0, 0, 0, 0, utc).toInstant().toEpochMilli(), range.endMs)
        assertTrue(range.startMs in range)
        assertFalse(range.endMs in range)
        assertFalse((range.startMs - 1) in range)

        val hawaii = ZoneId.of("Pacific/Honolulu")
        val localRange = ReviewCalendar.monthRange(YearMonth.of(2026, 2), hawaii)
        assertEquals(ZonedDateTime.of(2026, 2, 1, 0, 0, 0, 0, hawaii).toInstant().toEpochMilli(), localRange.startMs)
        assertEquals(ZonedDateTime.of(2026, 3, 1, 0, 0, 0, 0, hawaii).toInstant().toEpochMilli(), localRange.endMs)
    }

    @Test
    fun reminderIsStrictlyAfterNowOnChosenDayAtNine() {
        val zone = ZoneOffset.UTC
        val beforeDay = ZonedDateTime.of(LocalDate.of(2026, 12, 28), LocalTime.of(8, 30), zone)
        val sameDay = ReviewCalendar.nextReminderAt(beforeDay, 28)
        assertEquals(ZonedDateTime.of(2026, 12, 28, 9, 0, 0, 0, zone), sameDay)
        assertEquals(YearMonth.of(2026, 11), ReviewCalendar.targetMonthForReminder(sameDay))

        val afterNine = ZonedDateTime.of(LocalDate.of(2026, 12, 28), LocalTime.of(9, 30), zone)
        assertEquals(ZonedDateTime.of(2027, 1, 28, 9, 0, 0, 0, zone), ReviewCalendar.nextReminderAt(afterNine, 28))

        // Day 31 is not allowed. It is clamped to 28.
        val clamped = ReviewCalendar.nextReminderAt(
            ZonedDateTime.of(2026, 1, 1, 10, 0, 0, 0, zone),
            31,
        )
        assertEquals(28, clamped.dayOfMonth)
        assertEquals(1, clamped.monthValue)
    }

    @Test
    fun sizeFormatIsReadable() {
        assertEquals("0 B", SizeFormat.format(0))
        assertEquals("512 B", SizeFormat.format(512))
        assertEquals("2 KB", SizeFormat.format(2048))
        assertEquals("1.5 MB", SizeFormat.format(1536L * 1024))
        assertEquals("1 GB", SizeFormat.format(1024L * 1024 * 1024))
    }
}
