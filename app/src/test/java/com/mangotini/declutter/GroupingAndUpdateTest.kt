package com.mangotini.declutter

import com.mangotini.declutter.analysis.PhotoGrouper
import com.mangotini.declutter.data.ImageAnalysisDefaults
import com.mangotini.declutter.data.PhotoEntity
import com.mangotini.declutter.update.Changelog
import com.mangotini.declutter.update.ReleaseParser
import com.mangotini.declutter.update.UpdateSchedule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GroupingAndUpdateTest {
    private var nextId = 1L

    private fun photo(
        hash: Long,
        time: Long = 1_000_000L,
        width: Int = 4000,
        height: Int = 3000,
        sharpness: Double = 200.0,
        size: Long = 1_000_000L,
        path: String = "DCIM/Camera/",
        name: String = "IMG_$nextId.jpg",
        screenshot: Boolean = false,
        chat: Boolean = false,
    ): PhotoEntity {
        val id = nextId++
        return PhotoEntity(
            mediaId = id,
            uri = "content://media/external/images/media/$id",
            displayName = name,
            relativePath = path,
            dateTakenMs = time,
            dateModifiedMs = time,
            sizeBytes = size,
            width = width,
            height = height,
            pHash = hash,
            sharpness = sharpness,
            analyzerVersion = ImageAnalysisDefaults.ANALYZER_VERSION,
            isScreenshot = screenshot,
            isChatImage = chat,
        )
    }

    @Test
    fun exactAndNearDuplicatesAreGroupedByHashDistance() {
        val base = 0x0F0F0F0F0F0F0F0FL
        val near = base xor 0x7L // distance 3
        val other = base.inv()
        val a = photo(base, time = 1_000_000L)
        val b = photo(near, time = 1_000_000L)
        val c = photo(other, time = 9_000_000L)
        val groups = PhotoGrouper.duplicateGroups(listOf(a, b, c))
        assertEquals(1, groups.size)
        assertEquals(setOf(a.mediaId, b.mediaId), groups.single().photos.map { it.mediaId }.toSet())
    }

    @Test
    fun keeperIsHighestResolutionThenSharpest() {
        val hash = 0x00FF00FF00FF00FFL
        val bigSoft = photo(hash, width = 4000, height = 3000, sharpness = 50.0, size = 8_000_000)
        val bigSharp = photo(hash, width = 4000, height = 3000, sharpness = 300.0, size = 7_000_000)
        val smallSharp = photo(hash, width = 1920, height = 1080, sharpness = 500.0, size = 3_000_000)
        val group = PhotoGrouper.duplicateGroups(listOf(bigSoft, smallSharp, bigSharp)).single()
        assertEquals(bigSharp.mediaId, group.keeperId)
        assertEquals(2, group.nonKeepers.size)
        // Preview hash collisions can happen, so check the pure keeper rule too.
        assertEquals(bigSharp.mediaId, PhotoGrouper.keeperFor(listOf(bigSoft, smallSharp, bigSharp))?.mediaId)
    }

    @Test
    fun burstShotsWithinThreeSecondsAreGroupedEvenWhenTheyLookDifferent() {
        val t = 1_700_000_000_000L
        val first = photo(0x1111111111111111L, time = t)
        val second = photo(0x2222222222222222L, time = t + ImageAnalysisDefaults.BURST_GAP_MS)
        val justOutside = photo(0x3333333333333333L, time = t + ImageAnalysisDefaults.BURST_GAP_MS * 2 + 1)
        val groups = PhotoGrouper.duplicateGroups(listOf(first, second, justOutside))
        assertEquals(1, groups.size)
        assertEquals(setOf(first.mediaId, second.mediaId), groups.single().photos.map { it.mediaId }.toSet())
    }

    @Test
    fun burstWithDifferentShapeOrScreenshotDoesNotJoin() {
        val t = 1_700_000_000_000L
        val landscape = photo(0x1111111111111111L, time = t, width = 4000, height = 3000)
        val portrait = photo(0x2222222222222222L, time = t + 1000, width = 3000, height = 4000)
        assertEquals(0, PhotoGrouper.duplicateGroups(listOf(landscape, portrait)).size)

        val shot1 = photo(0x4444444444444444L, time = t + 10_000, screenshot = true, path = "DCIM/Screenshots/")
        val shot2 = photo(0x5555555555555555L, time = t + 11_000, screenshot = true, path = "DCIM/Screenshots/")
        assertEquals(0, PhotoGrouper.duplicateGroups(listOf(shot1, shot2)).size)
    }

    @Test
    fun unreadableOrSinglePhotosAreNotGrouped() {
        val a = photo(1L)
        assertEquals(0, PhotoGrouper.duplicateGroups(listOf(a)).size)
        val broken = photo(2L).copy(pHash = null, sharpness = null, analysisError = "Could not read")
        val group = PhotoGrouper.duplicateGroups(listOf(a, broken))
        assertEquals(0, group.size)
    }

    @Test
    fun releasesIgnoreAndroidLatestAndPreReleasesAndPickHighestBuild() {
        val json = """
            [
              {"tag_name":"android-latest","draft":false,"prerelease":false,"body":"Newest APK","assets":[
                {"name":"photo-declutter.apk","browser_download_url":"https://example.test/android-latest.apk"}
              ]},
              {"tag_name":"v1.0.0","draft":false,"prerelease":false,"body":"First","assets":[
                {"name":"photo-declutter-v1.0.0-build1.apk","browser_download_url":"https://example.test/v1.apk"},
                {"name":"photo-declutter-v1.0.0-build1.apk.sha256","browser_download_url":"https://example.test/v1.sha256"}
              ]},
              {"tag_name":"v1.1.0","draft":false,"prerelease":false,"body":"Second release notes","assets":[
                {"name":"photo-declutter-v1.1.0-build2.apk","browser_download_url":"https://example.test/v2.apk"},
                {"name":"photo-declutter-v1.1.0-build2.apk.sha256","browser_download_url":"https://example.test/v2.sha256"}
              ]},
              {"tag_name":"v1.2.0","draft":false,"prerelease":true,"body":"Beta","assets":[
                {"name":"photo-declutter-v1.2.0-build3.apk","browser_download_url":"https://example.test/v3.apk"}
              ]},
              {"tag_name":"v1.3.0","draft":true,"prerelease":false,"body":"Draft","assets":[
                {"name":"photo-declutter-v1.3.0-build4.apk","browser_download_url":"https://example.test/v4.apk"}
              ]}
            ]
        """.trimIndent()
        val update = ReleaseParser.newestUpdate(json, currentBuild = 1)
        assertNotNull(update)
        assertEquals(2, update!!.buildNumber)
        assertEquals("1.1.0", update.versionName)
        assertEquals("Second release notes", update.whatsNew)
        assertEquals("https://example.test/v2.apk", update.apkUrl)
        assertEquals("https://example.test/v2.sha256", update.checksumUrl)
        assertEquals("photo-declutter-v1.1.0-build2.apk", update.apkName)

        assertNull(ReleaseParser.newestUpdate(json, currentBuild = 2))
        assertEquals(2, ReleaseParser.newestUpdate(json, currentBuild = 0)?.buildNumber)
    }

    @Test
    fun checksumParserAcceptsSha256WithOptionalFileName() {
        val hex = "a".repeat(64)
        assertEquals(hex, ReleaseParser.parseChecksum(hex))
        assertEquals(hex, ReleaseParser.parseChecksum("$hex  photo-declutter.apk\n"))
        assertEquals(hex, ReleaseParser.parseChecksum("A".repeat(64)))
        assertNull(ReleaseParser.parseChecksum("not-a-checksum"))
        assertNull(ReleaseParser.parseChecksum("a".repeat(63)))
        assertNull(ReleaseParser.parseChecksum("g".repeat(64)))
    }

    @Test
    fun quietUpdateCheckRunsAtMostOncePerDay() {
        val day = UpdateSchedule.DAY_MS
        val now = 10 * day
        assertTrue(UpdateSchedule.shouldRunQuietCheck(0L, now))
        assertFalse(UpdateSchedule.shouldRunQuietCheck(now - 1, now))
        assertFalse(UpdateSchedule.shouldRunQuietCheck(now - day + 1, now))
        assertTrue(UpdateSchedule.shouldRunQuietCheck(now - day, now))
        assertTrue(UpdateSchedule.shouldRunQuietCheck(1L, now))
        assertFalse("a clock moved backwards should not cause extra checks", UpdateSchedule.shouldRunQuietCheck(now + 1000, now))
    }

    @Test
    fun changelogParserReadsNewestFirstSections() {
        val markdown = """
            # Changelog

            Some intro that is ignored.

            ## 1.1.0 - 2027-02-01

            ### Added
            - New thing
            - Another thing

            ### Fixed
            - A bug

            ## 1.0.0 - 2026-12-28

            ### First release
            - First item
        """.trimIndent()
        val entries = Changelog.parse(markdown)
        assertEquals(listOf("1.1.0", "1.0.0"), entries.map { it.version })
        assertEquals("2027-02-01", entries.first().date)
        assertEquals(2, entries.first().sections.size)
        assertEquals("Added", entries.first().sections[0].title)
        assertEquals(listOf("New thing", "Another thing"), entries.first().sections[0].items)
        assertEquals("Fixed", entries.first().sections[1].title)
        assertEquals(listOf("A bug"), entries.first().sections[1].items)
        assertEquals("First release", entries.last().sections.single().title)
        assertEquals("First item", entries.last().sections.single().items.single())
    }

    @Test
    fun rootChangelogHasCurrentVersion() {
        val file = listOf(java.io.File("../CHANGELOG.md"), java.io.File("CHANGELOG.md")).firstOrNull { it.exists() }
        assertNotNull("CHANGELOG.md should exist at the repo root", file)
        val entries = Changelog.parse(file!!.readText())
        assertEquals("1.0.0", entries.first().version)
        assertTrue(entries.first().sections.flatMap { it.items }.any { it.contains("swipe", ignoreCase = true) })
    }
}
