package com.mangotini.declutter.analysis

import com.mangotini.declutter.data.ImageAnalysisDefaults
import com.mangotini.declutter.data.PhotoEntity

data class DuplicateGroup(
    val key: String,
    val photos: List<PhotoEntity>,
    val keeperId: Long,
) {
    val nonKeepers: List<PhotoEntity> get() = photos.filter { it.mediaId != keeperId }
}

/**
 * Groups photos that look the same (small perceptual-hash distance) or that were taken
 * within a few seconds of each other (a burst). It is pure so unit tests can check it.
 */
object PhotoGrouper {
    fun duplicateGroups(photos: List<PhotoEntity>): List<DuplicateGroup> {
        val candidates = photos.filter { it.isAnalyzable }
        if (candidates.size < 2) return emptyList()

        val parent = IntArray(candidates.size) { it }
        fun find(x: Int): Int {
            var n = x
            while (parent[n] != n) {
                parent[n] = parent[parent[n]]
                n = parent[n]
            }
            return n
        }
        fun union(a: Int, b: Int) {
            val ra = find(a)
            val rb = find(b)
            if (ra != rb) parent[rb] = ra
        }

        // Near-duplicate and exact-hash links.
        for (i in candidates.indices) {
            val a = candidates[i]
            for (j in i + 1 until candidates.size) {
                val b = candidates[j]
                if (ImageAnalyzer.hammingDistance(a.pHash!!, b.pHash!!) <= ImageAnalysisDefaults.NEAR_DUPLICATE_MAX_DISTANCE) {
                    union(i, j)
                }
            }
        }

        // Burst links: consecutive camera shots within the gap and with a similar shape.
        val burstCandidates = candidates
            .filter { !it.isScreenshot && !it.isChatImage }
            .sortedBy { it.dateTakenMs }
        for (i in 1 until burstCandidates.size) {
            val a = burstCandidates[i - 1]
            val b = burstCandidates[i]
            val gap = b.dateTakenMs - a.dateTakenMs
            if (gap in 0..ImageAnalysisDefaults.BURST_GAP_MS && sameShape(a, b)) {
                union(candidates.indexOf(a), candidates.indexOf(b))
            }
        }

        val grouped = LinkedHashMap<Int, MutableList<PhotoEntity>>()
        for (i in candidates.indices) {
            grouped.getOrPut(find(i)) { mutableListOf() }.add(candidates[i])
        }

        return grouped.values
            .filter { it.size >= 2 }
            .map { members ->
                val sorted = members.sortedWith(
                    compareByDescending<PhotoEntity> { it.pixels }
                        .thenByDescending { it.sharpness ?: 0.0 }
                        .thenByDescending { it.sizeBytes }
                        .thenBy { it.mediaId },
                )
                val keeper = sorted.first()
                DuplicateGroup(
                    key = members.map { it.mediaId }.sorted().joinToString("-"),
                    photos = sorted,
                    keeperId = keeper.mediaId,
                )
            }
            .sortedWith(
                compareByDescending<DuplicateGroup> { it.nonKeepers.sumOf { p -> p.sizeBytes } }
                    .thenBy { it.key },
            )
    }

    fun keeperFor(photos: List<PhotoEntity>): PhotoEntity? = photos.maxWithOrNull(
        compareBy<PhotoEntity> { it.pixels }
            .thenBy { it.sharpness ?: 0.0 }
            .thenBy { it.sizeBytes },
    )

    private fun sameShape(a: PhotoEntity, b: PhotoEntity): Boolean {
        if (a.width <= 0 || a.height <= 0 || b.width <= 0 || b.height <= 0) return false
        val arA = a.width.toDouble() / a.height
        val arB = b.width.toDouble() / b.height
        return kotlin.math.abs(arA - arB) <= 0.12 * maxOf(arA, arB)
    }
}
