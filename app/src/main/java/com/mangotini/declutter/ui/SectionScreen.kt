package com.mangotini.declutter.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mangotini.declutter.analysis.DuplicateGroup
import com.mangotini.declutter.analysis.SizeFormat
import com.mangotini.declutter.data.Decision
import com.mangotini.declutter.data.PhotoEntity
import com.mangotini.declutter.ui.theme.Cream
import com.mangotini.declutter.ui.theme.CreamDeep
import com.mangotini.declutter.ui.theme.Danger
import com.mangotini.declutter.ui.theme.DangerSoft
import com.mangotini.declutter.ui.theme.DeepTeal
import com.mangotini.declutter.ui.theme.InkSoft
import com.mangotini.declutter.ui.theme.Mango
import com.mangotini.declutter.ui.theme.MangoSoft
import com.mangotini.declutter.ui.theme.TealSoft
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun SectionScreen(
    section: SectionKind,
    viewModel: AppViewModel,
    onBack: () -> Unit,
    onOpenDeck: () -> Unit,
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val zone = remember { ZoneId.systemDefault() }
    val today = remember { ZonedDateTime.now(zone) }
    val month = remember(today) { YearMonth.from(today).minusMonths(1) }
    val monthName = month.month.getDisplayName(TextStyle.FULL, Locale.getDefault())
    val lastMonth = ui.lastMonth(month, zone)
    val deckItems = ui.sectionItems(section, month)

    Scaffold(
        containerColor = Cream,
        topBar = { BackTopBar(title = section.title, onBack = onBack) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!ui.resultsReady) {
                item {
                    InfoCard {
                        Text("Check your photos first", style = MaterialTheme.typography.titleMedium)
                        Gap(6.dp)
                        Text(
                            "Go back and check your photos so this section has something to show.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = InkSoft,
                        )
                    }
                }
            } else {
                item {
                    SectionIntroCard(
                        section = section,
                        monthName = monthName,
                        lastMonthCount = lastMonth.size,
                        groupCount = ui.groups.size,
                        duplicatePhotoCount = ui.groups.sumOf { it.photos.size },
                        likelyBlurryCount = ui.likelyBlurry().size,
                        analyzableCount = ui.analyzablePhotos.size,
                        screenshotCount = ui.screenshotSection().size,
                        canStart = deckItems.isNotEmpty(),
                        onStart = {
                            viewModel.openDeck(DeckRequest(section = section))
                            onOpenDeck()
                        },
                    )
                }

                when (section) {
                    SectionKind.DUPLICATES -> {
                        if (ui.groups.isEmpty()) {
                            item {
                                EmptySectionCard(
                                    "No duplicates or burst photos found",
                                    "Photos that look the same, or were taken within a few seconds of each other, will be grouped here.",
                                )
                            }
                        } else {
                            item {
                                Text(
                                    "Tap a photo to choose a different keeper. “Keep keeper, mark rest” marks every other photo in that group for delete.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = InkSoft,
                                    modifier = Modifier.padding(horizontal = 4.dp),
                                )
                            }
                            items(ui.groups, key = { it.key }) { group ->
                                DuplicateGroupCard(
                                    group = group,
                                    marks = ui.marks,
                                    onKeepKeeper = { keeperId -> viewModel.keepKeeperAndMarkRest(group.key, keeperId) },
                                    onSwipeRest = { keeperId ->
                                        viewModel.openDeck(
                                            DeckRequest(
                                                section = SectionKind.DUPLICATES,
                                                groupKey = group.key,
                                                keeperId = keeperId,
                                            ),
                                        )
                                        onOpenDeck()
                                    },
                                )
                            }
                        }
                    }

                    SectionKind.BLURRY -> {
                        val all = ui.allBySharpnessWorstFirst()
                        if (all.isEmpty()) {
                            item {
                                EmptySectionCard(
                                    "No sharpness scores yet",
                                    "Photos that can be read will show here, worst first.",
                                )
                            }
                        } else {
                            items(all, key = { it.mediaId }) { photo ->
                                PhotoRow(
                                    photo = photo,
                                    decision = ui.marks[photo.mediaId],
                                    badge = if (photo.isLikelyBlurry) "Likely blurry" else "Looks sharp",
                                    badgeDanger = photo.isLikelyBlurry,
                                    metaExtra = "Sharpness ${(photo.sharpness ?: 0.0).roundToInt()}",
                                )
                            }
                        }
                    }

                    SectionKind.SCREENSHOTS -> {
                        val shots = ui.screenshotSection()
                        if (shots.isEmpty()) {
                            item {
                                EmptySectionCard(
                                    "No screenshots or chat images found",
                                    "Images saved in Screenshots folders or chat app folders will show here.",
                                )
                            }
                        } else {
                            items(shots, key = { it.mediaId }) { photo ->
                                PhotoRow(
                                    photo = photo,
                                    decision = ui.marks[photo.mediaId],
                                    badge = if (photo.isScreenshot) "Screenshot" else "Chat image",
                                    badgeDanger = false,
                                )
                            }
                        }
                    }

                    SectionKind.LAST_MONTH -> {
                        if (lastMonth.isEmpty()) {
                            item {
                                EmptySectionCard(
                                    "No photos from $monthName",
                                    "Photos taken last month will show here when there are some.",
                                )
                            }
                        } else {
                            items(lastMonth, key = { it.mediaId }) { photo ->
                                PhotoRow(photo = photo, decision = ui.marks[photo.mediaId])
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionIntroCard(
    section: SectionKind,
    monthName: String,
    lastMonthCount: Int,
    groupCount: Int,
    duplicatePhotoCount: Int,
    likelyBlurryCount: Int,
    analyzableCount: Int,
    screenshotCount: Int,
    canStart: Boolean,
    onStart: () -> Unit,
) {
    val (summary, explanation) = when (section) {
        SectionKind.LAST_MONTH -> "$lastMonthCount ${if (lastMonthCount == 1) "photo" else "photos"} from $monthName" to
            "One photo at a time. Swipe left to mark for delete, or right to keep. You can undo any choice."
        SectionKind.DUPLICATES -> "$groupCount ${if (groupCount == 1) "group" else "groups"} • $duplicatePhotoCount photos" to
            "Each group marks a best guess: the highest resolution photo, then the sharpest. Keeping one and marking the rest takes one tap."
        SectionKind.BLURRY -> "$likelyBlurryCount likely blurry • $analyzableCount checked" to
            "Worst sharpness first. This is only a guess, so nothing is marked until you choose. Swipe to review the likely blurry photos."
        SectionKind.SCREENSHOTS -> "$screenshotCount found" to
            "Screenshots and images saved by chat apps. These often pile up without being noticed."
    }
    InfoCard {
        Text(summary, style = MaterialTheme.typography.titleLarge)
        Gap(6.dp)
        Text(explanation, style = MaterialTheme.typography.bodyMedium, color = InkSoft)
        Gap(12.dp)
        Button(
            onClick = onStart,
            enabled = canStart,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .testTag("start_deck"),
        ) {
            Text(if (section == SectionKind.DUPLICATES) "Swipe all non-keepers" else "Start swiping")
        }
    }
}

@Composable
private fun EmptySectionCard(title: String, text: String) {
    InfoCard {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Gap(6.dp)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = InkSoft)
    }
}

@Composable
private fun DuplicateGroupCard(
    group: DuplicateGroup,
    marks: Map<Long, Decision>,
    onKeepKeeper: (Long) -> Unit,
    onSwipeRest: (Long) -> Unit,
) {
    var keeperId by rememberSaveable(group.key) { mutableStateOf(group.keeperId) }
    val bestGuess = keeperId == group.keeperId
    val savings = group.photos.filter { it.mediaId != keeperId }.sumOf { it.sizeBytes }
    InfoCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Group of ${group.photos.size}",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    "${SizeFormat.format(savings)} in the other photos",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSoft,
                )
            }
            Pill(
                text = if (bestGuess) "Best guess" else "Your pick",
                background = MangoSoft,
                foreground = Color(0xFF6B2B00),
            )
        }
        Gap(10.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            group.photos.forEach { photo ->
                val isKeeper = photo.mediaId == keeperId
                Column(modifier = Modifier.width(142.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { keeperId = photo.mediaId }
                            .testTag("keeper_choice_${photo.mediaId}"),
                    ) {
                        PhotoImage(
                            uri = photo.uri,
                            modifier = Modifier.fillMaxSize(),
                            maxSize = 384,
                            contentDescription = "Photo ${photo.displayName}. Tap to make keeper.",
                        )
                        if (isKeeper) {
                            KeeperBadge(
                                text = if (bestGuess) "Best guess" else "Your keeper",
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(6.dp),
                            )
                        }
                        val decision = marks[photo.mediaId]
                        if (decision != null) {
                            Pill(
                                text = if (decision == Decision.DELETE) "Marked" else "Kept",
                                background = if (decision == Decision.DELETE) DangerSoft else TealSoft,
                                foreground = if (decision == Decision.DELETE) Danger else DeepTeal,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(6.dp),
                            )
                        }
                    }
                    Gap(4.dp)
                    Text(
                        "${photo.width} × ${photo.height}",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                    )
                    Text(
                        photo.displayName,
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSoft,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Gap(12.dp)
        Button(
            onClick = { onKeepKeeper(keeperId) },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("keep_group_${group.key}"),
        ) {
            Text("Keep keeper, mark rest")
        }
        Gap(6.dp)
        OutlinedButton(
            onClick = { onSwipeRest(keeperId) },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Swipe the other photos")
        }
    }
}

@Composable
private fun PhotoRow(
    photo: PhotoEntity,
    decision: Decision?,
    badge: String? = null,
    badgeDanger: Boolean = false,
    metaExtra: String? = null,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Thumbnail(photo = photo, size = 78.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    photo.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Gap(2.dp)
                Text(
                    listOfNotNull(
                        formatDate(photo.dateTakenMs),
                        SizeFormat.format(photo.sizeBytes),
                        metaExtra,
                    ).joinToString(" • "),
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSoft,
                    maxLines = 2,
                )
                if (badge != null || decision != null) {
                    Gap(6.dp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (badge != null) {
                            Pill(
                                text = badge,
                                background = if (badgeDanger) DangerSoft else CreamDeep,
                                foreground = if (badgeDanger) Danger else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (decision != null) {
                            Pill(
                                text = if (decision == Decision.DELETE) "Marked for delete" else "Kept",
                                background = if (decision == Decision.DELETE) DangerSoft else TealSoft,
                                foreground = if (decision == Decision.DELETE) Danger else DeepTeal,
                            )
                        }
                    }
                }
            }
        }
    }
}
