package com.mangotini.declutter.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.mangotini.declutter.BuildConfig
import com.mangotini.declutter.analysis.SizeFormat
import com.mangotini.declutter.ui.theme.InkSoft
import com.mangotini.declutter.ui.theme.MangoSoft
import com.mangotini.declutter.update.ApkInstaller
import com.mangotini.declutter.update.AvailableUpdate
import kotlinx.coroutines.launch
import java.io.File

private enum class DownloadPhase { READY, DOWNLOADING, FAILED, DONE }

@Composable
fun UpdateDialog(
    update: AvailableUpdate,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val updateCenter = remember { (context.applicationContext as com.mangotini.declutter.DeclutterApp).container.updateCenter }
    var phase by remember(update.buildNumber) { mutableStateOf(DownloadPhase.READY) }
    var progress by remember(update.buildNumber) { mutableFloatStateOf(0f) }
    var progressText by remember(update.buildNumber) { mutableStateOf("") }
    var error by remember(update.buildNumber) { mutableStateOf<String?>(null) }
    var apk by remember(update.buildNumber) { mutableStateOf<File?>(null) }
    var waitingForInstallPermission by remember(update.buildNumber) { mutableStateOf(false) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (waitingForInstallPermission) waitingForInstallPermission = false
    }

    val startDownload: () -> Unit = {
        scope.launch {
            phase = DownloadPhase.DOWNLOADING
            error = null
            progress = 0f
            progressText = "Starting download…"
            try {
                val file = updateCenter.downloadApk(update) { downloaded, total ->
                    if (total > 0L) {
                        progress = (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                        progressText = "${SizeFormat.format(downloaded)} of ${SizeFormat.format(total)}"
                    } else {
                        progressText = SizeFormat.format(downloaded)
                    }
                }
                apk = file
                phase = DownloadPhase.DONE
            } catch (_: Exception) {
                phase = DownloadPhase.FAILED
                error = "The update could not be downloaded. Check your internet connection and try again."
            }
        }
        Unit
    }

    AlertDialog(
        onDismissRequest = { if (phase != DownloadPhase.DOWNLOADING) onDismiss() },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = {
            Text("Update to v${update.versionName}", style = MaterialTheme.typography.headlineSmall)
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "A newer version is ready. You have version ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE}); this is build ${update.buildNumber}.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (update.whatsNew.isNotBlank()) {
                    Gap(12.dp)
                    Text("What's new", style = MaterialTheme.typography.titleSmall)
                    Gap(4.dp)
                    Surface(shape = RoundedCornerShape(14.dp), color = MangoSoft) {
                        Text(
                            update.whatsNew,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                when (phase) {
                    DownloadPhase.DOWNLOADING -> {
                        Gap(14.dp)
                        if (progress > 0f) {
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp),
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(8.dp))
                        }
                        Gap(6.dp)
                        Text(progressText, style = MaterialTheme.typography.bodySmall, color = InkSoft)
                    }
                    DownloadPhase.FAILED -> {
                        Gap(12.dp)
                        Text(
                            error ?: "The update could not be downloaded.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    DownloadPhase.DONE -> {
                        Gap(12.dp)
                        Text(
                            "Downloaded and checked. Android will ask you to confirm the install.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.secondary,
                            fontWeight = FontWeight.Medium,
                        )
                        if (waitingForInstallPermission) {
                            Gap(8.dp)
                            Text(
                                "Allow Photo Declutter to install apps in phone settings, then come back and tap Install update again.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                    DownloadPhase.READY -> Unit
                }
            }
        },
        confirmButton = {
            when {
                apk != null -> {
                    Button(
                        onClick = {
                            val file = apk ?: return@Button
                            val started = runCatching { ApkInstaller.install(context, file) }.getOrDefault(false)
                            if (started) {
                                waitingForInstallPermission = false
                            } else if (!ApkInstaller.canInstall(context)) {
                                waitingForInstallPermission = true
                            } else {
                                error = "Android could not open the installer on this phone."
                                phase = DownloadPhase.FAILED
                                apk = null
                            }
                        },
                        modifier = Modifier.testTag("install_update"),
                    ) {
                        Text(if (waitingForInstallPermission) "Try install again" else "Install update")
                    }
                }
                phase == DownloadPhase.DOWNLOADING -> {
                    Button(onClick = {}, enabled = false) { Text("Downloading…") }
                }
                else -> {
                    Button(onClick = startDownload, modifier = Modifier.testTag("download_update")) {
                        Text(if (phase == DownloadPhase.FAILED) "Try download again" else "Download update")
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = phase != DownloadPhase.DOWNLOADING) {
                Text(if (apk != null) "Later" else "Not now")
            }
        },
    )
}
