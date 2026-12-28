package com.mangotini.declutter.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BlurOn
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mangotini.declutter.analysis.ReviewCalendar
import com.mangotini.declutter.analysis.SizeFormat
import com.mangotini.declutter.ui.theme.Cream
import com.mangotini.declutter.ui.theme.CreamDeep
import com.mangotini.declutter.ui.theme.DeepTeal
import com.mangotini.declutter.ui.theme.InkSoft
import com.mangotini.declutter.ui.theme.Mango
import com.mangotini.declutter.ui.theme.MangoSoft
import com.mangotini.declutter.ui.theme.Sunny
import com.mangotini.declutter.ui.theme.TealSoft
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.TextStyle
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: AppViewModel,
    onOpenSection: (SectionKind) -> Unit,
    onOpenReview: () -> Unit,
    onOpenSettings: () -> Unit,
    onAllowAccess: () -> Unit,
    onSelectMore: () -> Unit,
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val zone = remember { ZoneId.systemDefault() }
    val today = remember { ZonedDateTime.now(zone) }
    val month = remember(today) { ReviewCalendar.previousMonth(today) }

    Scaffold(
        containerColor = Cream,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            "Photo Declutter",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.ExtraBold,
                        )
                        Text("A calmer camera roll", style = MaterialTheme.typography.bodySmall, color = InkSoft)
                    }
                },
                actions = {
                    IconButton(
                        onClick = onOpenReview,
                        modifier = Modifier.testTag("home_review"),
                    ) {
                        BadgedBox(
                            badge = {
                                if (ui.markedPhotos.isNotEmpty()) {
                                    Badge { Text(ui.markedPhotos.size.toString()) }
                                }
                            },
                        ) {
                            Icon(Icons.Outlined.DeleteSweep, contentDescription = "Review marked photos")
                        }
                    }
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.testTag("home_settings"),
                    ) {
                        Icon(Icons.Outlined.Settings, contentDescription = "Settings")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Cream),
            )
        },
        bottomBar = {
            if (ui.resultsReady && ui.markedPhotos.isNotEmpty()) {
                ReviewSummaryBar(
                    count = ui.markedPhotos.size,
                    bytes = ui.markedBytes,
                    onOpenReview = onOpenReview,
                )
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { PrivacyStrip() }

            when (ui.access) {
                PhotoAccess.NONE -> {
                    item { AccessCard(wasDenied = ui.wasDenied, onAllowAccess = onAllowAccess) }
                }
                PhotoAccess.PARTIAL -> {
                    item { PartialAccessCard(onSelectMore = onSelectMore) }
                }
                PhotoAccess.FULL -> Unit
            }

            if (ui.access != PhotoAccess.NONE) {
                item { ScanCard(ui = ui, onStart = viewModel::startScan, onCancel = viewModel::cancelScan) }

                if (ui.resultsReady) {
                    if (ui.photos.isEmpty()) {
                        item {
                            InfoCard {
                                Text("No photos found on this phone", style = MaterialTheme.typography.titleMedium)
                                Gap(6.dp)
                                Text(
                                    if (ui.access == PhotoAccess.PARTIAL) {
                                        "No photos are shared with Photo Declutter yet. Tap “Select more photos” to choose some."
                                    } else {
                                        "Photos saved on this phone will show up here. Pull them in from your camera or downloads, then check again."
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = InkSoft,
                                )
                            }
                        }
                    } else {
                        val lastMonth = ui.lastMonth(month)
                        val blurry = ui.likelyBlurry()
                        val screenshots = ui.screenshotSection()
                        val monthName = month.month.getDisplayName(TextStyle.FULL, Locale.getDefault())
                        val duplicatePhotos = ui.groups.sumOf { it.photos.size }

                        item {
                            Text(
                                "What would you like to tidy?",
                                style = MaterialTheme.typography.titleLarge,
                                modifier = Modifier.padding(top = 4.dp, bottom = 2.dp),
                            )
                        }
                        item {
                            SectionCard(
                                title = SectionKind.DUPLICATES.title,
                                subtitle = if (ui.groups.isEmpty()) {
                                    "No duplicate or burst photos found"
                                } else {
                                    "${ui.groups.size} ${if (ui.groups.size == 1) "group" else "groups"} to compare"
                                },
                                countText = if (ui.groups.isEmpty()) "All clear" else "$duplicatePhotos photos",
                                icon = Icons.Outlined.Collections,
                                tint = Mango,
                                background = MangoSoft,
                                onClick = { onOpenSection(SectionKind.DUPLICATES) },
                                testTag = "section_duplicates",
                            )
                        }
                        item {
                            SectionCard(
                                title = SectionKind.BLURRY.title,
                                subtitle = "Worst first. You always confirm.",
                                countText = if (blurry.isEmpty()) "No likely blur" else "${blurry.size} likely blurry",
                                icon = Icons.Outlined.BlurOn,
                                tint = Color(0xFF725B00),
                                background = Color(0xFFFFEDB8),
                                onClick = { onOpenSection(SectionKind.BLURRY) },
                                testTag = "section_blurry",
                            )
                        }
                        item {
                            SectionCard(
                                title = SectionKind.SCREENSHOTS.title,
                                subtitle = "${screenshots.count { it.isScreenshot }} screenshots • ${screenshots.count { it.isChatImage }} chat images",
                                countText = if (screenshots.isEmpty()) "None found" else "${screenshots.size} found",
                                icon = Icons.Outlined.Forum,
                                tint = DeepTeal,
                                background = TealSoft,
                                onClick = { onOpenSection(SectionKind.SCREENSHOTS) },
                                testTag = "section_screenshots",
                            )
                        }
                        item {
                            SectionCard(
                                title = SectionKind.LAST_MONTH.title,
                                subtitle = if (lastMonth.isEmpty()) {
                                    "No photos from $monthName yet"
                                } else {
                                    "Photos from $monthName"
                                },
                                countText = "${lastMonth.size} ${if (lastMonth.size == 1) "photo" else "photos"}",
                                icon = Icons.Outlined.CalendarMonth,
                                tint = Color(0xFF5B3E86),
                                background = Color(0xFFEDE3F8),
                                onClick = { onOpenSection(SectionKind.LAST_MONTH) },
                                testTag = "section_last_month",
                            )
                        }

                        if (ui.groups.isEmpty() && blurry.isEmpty() && screenshots.isEmpty() && lastMonth.isEmpty()) {
                            item {
                                Text(
                                    "Your library looks tidy. Check again whenever you add new photos.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = InkSoft,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AccessCard(wasDenied: Boolean, onAllowAccess: () -> Unit) {
    val context = LocalContext.current
    InfoCard {
        Text("A tidy camera roll, without the fuss", style = MaterialTheme.typography.titleLarge)
        Gap(8.dp)
        Text(
            "Let Photo Declutter look at the photos on this phone. It finds duplicates, burst shots, likely blurry photos, screenshots, and chat images so you can pick what to keep.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Gap(10.dp)
        Text(
            "Nothing leaves your phone. No account, no ads, no tracking.",
            style = MaterialTheme.typography.bodyMedium,
            color = DeepTeal,
            fontWeight = FontWeight.SemiBold,
        )
        if (wasDenied) {
            Gap(10.dp)
            Text(
                "Photo access is off. You can allow it again, or open phone settings.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
        Gap(14.dp)
        Button(
            onClick = onAllowAccess,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .testTag("allow_access"),
        ) {
            Text("Allow photo access")
        }
        TextButton(
            onClick = { openAppDetailsSettings(context) },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Open phone settings")
        }
    }
}

@Composable
private fun PartialAccessCard(onSelectMore: () -> Unit) {
    InfoCard(container = MangoSoft) {
        Text("You shared only some photos", style = MaterialTheme.typography.titleMedium, color = Color(0xFF5A2600))
        Gap(6.dp)
        Text(
            "Photo Declutter can check only the photos you selected. Other photos on this phone are not included.",
            style = MaterialTheme.typography.bodyMedium,
            color = Color(0xFF5A2600),
        )
        Gap(12.dp)
        Button(onClick = onSelectMore, modifier = Modifier.testTag("select_more")) {
            Text("Select more photos")
        }
    }
}

@Composable
private fun ScanCard(ui: AppUiState, onStart: () -> Unit, onCancel: () -> Unit) {
    val scan = ui.scan
    InfoCard {
        when {
            scan.running -> {
                Text("Checking your photos", style = MaterialTheme.typography.titleMedium)
                Gap(8.dp)
                if (scan.total > 0) {
                    LinearProgressIndicator(
                        progress = { scan.checked.toFloat() / scan.total.toFloat() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .testTag("scan_progress"),
                    )
                    Gap(8.dp)
                    Text(
                        "Checking ${scan.checked} of ${scan.total} photos",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.testTag("scan_progress_text"),
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .testTag("scan_progress"),
                    )
                    Gap(8.dp)
                    Text("Looking for photos on this phone…", style = MaterialTheme.typography.bodyMedium)
                }
                Gap(6.dp)
                Text(
                    "You can keep using the phone. Cancel saves the work done so far.",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSoft,
                )
                Gap(10.dp)
                OutlinedButton(onClick = onCancel, modifier = Modifier.testTag("cancel_scan")) {
                    Text("Cancel")
                }
            }
            ui.resultsReady -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "${ui.photos.size} ${if (ui.photos.size == 1) "photo" else "photos"} checked",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text("Saved on this phone", style = MaterialTheme.typography.bodySmall, color = InkSoft)
                    }
                    TextButton(onClick = onStart, modifier = Modifier.testTag("rescan")) {
                        Text("Check again")
                    }
                }
                if (scan.error != null) {
                    Gap(6.dp)
                    Text(scan.error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                } else if (!scan.running && scan.checked in 1 until scan.total) {
                    Gap(6.dp)
                    Text(
                        "Check stopped at ${scan.checked} of ${scan.total}. Tap Check again to continue.",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSoft,
                    )
                }
            }
            else -> {
                Text("Find photos to tidy", style = MaterialTheme.typography.titleMedium)
                Gap(4.dp)
                Text(
                    "Photo Declutter will check your photos for duplicates, burst shots, blurry photos, screenshots, and chat images. All work stays on this phone.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkSoft,
                )
                if (scan.error != null) {
                    Gap(8.dp)
                    Text(scan.error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                } else if (scan.checked in 1 until scan.total) {
                    Gap(8.dp)
                    Text(
                        "Check stopped at ${scan.checked} of ${scan.total}. Your finished work is saved.",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSoft,
                    )
                }
                Gap(12.dp)
                Button(
                    onClick = onStart,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("start_scan"),
                ) {
                    Text(if (scan.error != null || scan.checked > 0) "Try again" else "Check my photos")
                }
            }
        }
    }
}

@Composable
private fun SectionCard(
    title: String,
    subtitle: String,
    countText: String,
    icon: ImageVector,
    tint: Color,
    background: Color,
    onClick: () -> Unit,
    testTag: String,
) {
    Card(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .padding(0.dp)
                    .then(Modifier),
                contentAlignment = Alignment.Center,
            ) {
                Surface(shape = CircleShape, color = background, modifier = Modifier.size(52.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(26.dp))
                    }
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = InkSoft)
            }
            Text(
                countText,
                style = MaterialTheme.typography.labelMedium,
                color = tint,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun ReviewSummaryBar(count: Int, bytes: Long, onOpenReview: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 10.dp,
        tonalElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("$count marked for delete", style = MaterialTheme.typography.titleSmall)
                Text(
                    "About ${SizeFormat.format(bytes)} could be freed",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSoft,
                )
            }
            Button(onClick = onOpenReview, modifier = Modifier.testTag("open_review")) {
                Text("Review")
            }
        }
    }
}
