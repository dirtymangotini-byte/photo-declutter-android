package com.mangotini.declutter.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mangotini.declutter.analysis.ReviewCalendar
import com.mangotini.declutter.ui.theme.Cream
import com.mangotini.declutter.ui.theme.DeepTeal
import com.mangotini.declutter.ui.theme.InkSoft
import com.mangotini.declutter.ui.theme.MangoSoft
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun SettingsScreen(
    viewModel: AppViewModel,
    onBack: () -> Unit,
    onOpenWhatsNew: () -> Unit,
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val settings = ui.settings

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            viewModel.updateReminder(true)
            viewModel.showMessage("Reminder is on.")
        } else {
            viewModel.showMessage("Notifications are off, so the reminder cannot be shown. Allow notifications in phone settings to use it.")
        }
    }

    val onReminderToggle: (Boolean) -> Unit = { enabled ->
        if (!enabled) {
            viewModel.updateReminder(false)
            viewModel.showMessage("Reminder is off.")
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.updateReminder(true)
            viewModel.showMessage("Reminder is on.")
        }
    }

    val notificationsBlocked = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
        PackageManager.PERMISSION_GRANTED

    val nextReminder = remember(settings.reminderEnabled, settings.reminderDay) {
        if (settings.reminderEnabled) {
            val now = ZonedDateTime.now(ZoneId.systemDefault())
            DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.getDefault()).format(ReviewCalendar.nextReminderAt(now, settings.reminderDay))
        } else null
    }

    Scaffold(
        containerColor = Cream,
        topBar = { BackTopBar(title = "Settings", onBack = onBack) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Text("Reminders", style = MaterialTheme.typography.titleLarge)
            }
            item {
                InfoCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Monthly review reminder", style = MaterialTheme.typography.titleMedium)
                            Gap(4.dp)
                            Pill(
                                text = if (settings.reminderEnabled) "On" else "Off",
                                background = if (settings.reminderEnabled) MangoSoft else MaterialTheme.colorScheme.surfaceVariant,
                                foreground = if (settings.reminderEnabled) MaterialTheme.colorScheme.onPrimaryContainer else InkSoft,
                            )
                        }
                        Switch(
                            checked = settings.reminderEnabled,
                            onCheckedChange = onReminderToggle,
                            modifier = Modifier.testTag("reminder_switch"),
                        )
                    }
                    Gap(10.dp)
                    Text(
                        "Reminder is ${if (settings.reminderEnabled) "on" else "off"}. When on, Photo Declutter sends one notification a month at about 09:00 on the day you choose. It says to review last month's photos. You can tap it to start swiping those photos.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = InkSoft,
                    )
                    if (settings.reminderEnabled) {
                        Gap(12.dp)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column {
                                Text("Reminder day", style = MaterialTheme.typography.titleSmall)
                                Text("Day ${settings.reminderDay} of each month", style = MaterialTheme.typography.bodySmall, color = InkSoft)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = { viewModel.updateReminderDay(settings.reminderDay - 1) },
                                    enabled = settings.reminderDay > 1,
                                    modifier = Modifier.testTag("reminder_day_minus"),
                                ) {
                                    Icon(Icons.Outlined.Remove, contentDescription = "Earlier day")
                                }
                                Text(
                                    settings.reminderDay.toString(),
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier
                                        .padding(horizontal = 6.dp)
                                        .testTag("reminder_day_value"),
                                )
                                IconButton(
                                    onClick = { viewModel.updateReminderDay(settings.reminderDay + 1) },
                                    enabled = settings.reminderDay < 28,
                                    modifier = Modifier.testTag("reminder_day_plus"),
                                ) {
                                    Icon(Icons.Outlined.Add, contentDescription = "Later day")
                                }
                            }
                        }
                        if (nextReminder != null) {
                            Gap(6.dp)
                            Text(
                                "Next reminder: $nextReminder at about 09:00",
                                style = MaterialTheme.typography.bodySmall,
                                color = DeepTeal,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    if (notificationsBlocked) {
                        Gap(10.dp)
                        Text(
                            "Notifications are blocked for Photo Declutter. The reminder cannot appear until you allow them.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                        Gap(8.dp)
                        OutlinedButton(
                            onClick = { openNotificationSettings(context) },
                            modifier = Modifier.testTag("notification_settings"),
                        ) {
                            Text("Open notification settings")
                        }
                    }
                }
            }

            item {
                Text("About", style = MaterialTheme.typography.titleLarge)
            }
            item {
                InfoCard {
                    Text("Photo Declutter", style = MaterialTheme.typography.titleMedium)
                    VersionLine()
                    Gap(8.dp)
                    Text(
                        "A free, open-source photo clean-up app. No accounts, no ads, no subscriptions, no tracking, and no upload. Everything is checked on this phone.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = InkSoft,
                    )
                    Gap(8.dp)
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onOpenWhatsNew)
                            .padding(vertical = 14.dp)
                            .testTag("whats_new_row"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("What's new", style = MaterialTheme.typography.titleSmall)
                            Text("Release notes for each version", style = MaterialTheme.typography.bodySmall, color = InkSoft)
                        }
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !ui.updateChecking, onClick = viewModel::checkForUpdatesManually)
                            .padding(vertical = 14.dp)
                            .testTag("check_updates_row"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Check for updates", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Checks this app's public releases. Also checked quietly at most once a day when the app opens.",
                                style = MaterialTheme.typography.bodySmall,
                                color = InkSoft,
                            )
                        }
                        if (ui.updateChecking) {
                            CircularProgressIndicator(
                                modifier = Modifier
                                    .size(22.dp)
                                    .testTag("update_check_progress"),
                                strokeWidth = 2.5.dp,
                            )
                        } else {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    TextButton(
                        onClick = { openSourcePage(context) },
                        modifier = Modifier.testTag("source_button"),
                    ) {
                        Text("Source code on GitHub (GPL-3.0)")
                    }
                }
            }
        }
    }
}
