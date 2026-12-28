package com.mangotini.declutter.update

data class AvailableUpdate(
    val versionName: String,
    val buildNumber: Int,
    val whatsNew: String,
    val apkUrl: String,
    val checksumUrl: String? = null,
    val apkName: String = "photo-declutter.apk",
)

sealed interface CheckOutcome {
    data object UpToDate : CheckOutcome
    data class Found(val update: AvailableUpdate) : CheckOutcome
    data class Failed(val message: String) : CheckOutcome
}

object UpdateSchedule {
    const val DAY_MS = 24L * 60L * 60L * 1000L

    /** A quiet check runs when there was no earlier check, or at least one day has passed. */
    fun shouldRunQuietCheck(lastCheckAt: Long, now: Long): Boolean =
        lastCheckAt <= 0L || (now >= lastCheckAt && now - lastCheckAt >= DAY_MS)
}

object ReleaseParser {
    private val assetRegex = Regex("""^photo-declutter-v([0-9][A-Za-z0-9._-]*)-build(\d+)\.apk$""")

    /**
     * Reads the public GitHub releases JSON and returns the newest versioned release
     * whose build number is higher than [currentBuild]. The moving android-latest
     * release is ignored on purpose.
     */
    fun newestUpdate(releasesJson: String, currentBuild: Int): AvailableUpdate? {
        val releases = org.json.JSONArray(releasesJson)
        var best: AvailableUpdate? = null
        for (i in 0 until releases.length()) {
            val release = releases.optJSONObject(i) ?: continue
            if (release.optBoolean("draft", false) || release.optBoolean("prerelease", false)) continue
            val tag = release.optString("tag_name")
            if (tag == "android-latest") continue
            val body = release.optString("body").orEmpty()
            val assets = release.optJSONArray("assets") ?: continue
            for (j in 0 until assets.length()) {
                val asset = assets.optJSONObject(j) ?: continue
                val name = asset.optString("name")
                val match = assetRegex.matchEntire(name) ?: continue
                val versionName = match.groupValues[1]
                val build = match.groupValues[2].toIntOrNull() ?: continue
                if (build <= currentBuild) continue
                val url = asset.optString("browser_download_url")
                if (url.isBlank()) continue
                var checksumUrl: String? = null
                for (k in 0 until assets.length()) {
                    val other = assets.optJSONObject(k) ?: continue
                    if (other.optString("name") == "$name.sha256") {
                        checksumUrl = other.optString("browser_download_url").takeIf { it.isNotBlank() }
                        break
                    }
                }
                if (best == null || build > best!!.buildNumber) {
                    best = AvailableUpdate(
                        versionName = versionName,
                        buildNumber = build,
                        whatsNew = body.trim(),
                        apkUrl = url,
                        checksumUrl = checksumUrl,
                        apkName = name,
                    )
                }
            }
        }
        return best
    }

    /** Returns the lowercase hex SHA-256 from a checksum file, or null if it is not valid. */
    fun parseChecksum(text: String): String? {
        val token = text.trim().split(Regex("\\s+")).firstOrNull()?.lowercase() ?: return null
        return token.takeIf { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } }
    }
}
