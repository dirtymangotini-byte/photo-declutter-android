package com.mangotini.declutter.ui

import android.app.Activity
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mangotini.declutter.analysis.SizeFormat
import com.mangotini.declutter.data.PhotoEntity
import com.mangotini.declutter.ui.theme.Cream
import com.mangotini.declutter.ui.theme.Danger
import com.mangotini.declutter.ui.theme.DangerSoft
import com.mangotini.declutter.ui.theme.DeepTeal
import com.mangotini.declutter.ui.theme.InkSoft
import com.mangotini.declutter.ui.theme.TealSoft

@Composable
fun ReviewScreen(
    viewModel: AppViewModel,
    onBack: () -> Unit,
    onGoHome: () -> Unit,
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val marked = ui.markedPhotos

    val deleteLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        viewModel.onDeleteRequestResult(result.resultCode == Activity.RESULT_OK)
    }

    Scaffold(
        containerColor = Cream,
        topBar = { BackTopBar(title = "Review & delete", onBack = onBack) },
        bottomBar = {
            if (ui.resultsReady && marked.isNotEmpty() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 10.dp) {
                    Button(
                        onClick = {
                            try {
                                val uris = marked.map { Uri.parse(it.uri) }
                                val request = MediaStore.createDeleteRequest(context.contentResolver, uris)
                                deleteLauncher.launch(IntentSenderRequest.Builder(request.intentSender).build())
                            } catch (_: Exception) {
                                viewModel.showMessage("Android could not open the delete dialog. Nothing was deleted.")
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                            .height(56.dp)
                            .testTag("delete_marked"),
                        colors = ButtonDefaults.buttonColors(containerColor = Danger, contentColor = Color.White),
                        shape = RoundedCornerShape(18.dp),
                    ) {
                        Text(
                            "Delete ${marked.size} ${if (marked.size == 1) "photo" else "photos"}",
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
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
            item {
                InfoCard(container = TealSoft) {
                    Text(
                        "Only photos on this phone can be deleted.",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    Gap(4.dp)
                    Text(
                        "Google Photos cloud items are never shown or deleted. Android will show its own confirmation before anything is removed, and you can still cancel there.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }

            if (!ui.resultsReady) {
                item {
                    InfoCard {
                        Text("Check your photos first", style = MaterialTheme.typography.titleMedium)
                        Gap(4.dp)
                        Text(
                            "Go back and check your photos before you review marked items.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = InkSoft,
                        )
                    }
                }
            } else if (marked.isEmpty()) {
                item {
                    InfoCard {
                        Text("Nothing marked yet", style = MaterialTheme.typography.titleLarge)
                        Gap(6.dp)
                        Text(
                            "When you mark photos for delete in a swipe deck, they will be listed here with the total space you could free.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = InkSoft,
                        )
                        Gap(12.dp)
                        Button(onClick = onGoHome, modifier = Modifier.fillMaxWidth()) {
                            Text("Back to home")
                        }
                    }
                }
            } else {
                item {
                    InfoCard {
                        Text(
                            "${marked.size} ${if (marked.size == 1) "photo" else "photos"} marked for delete",
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Gap(4.dp)
                        Text(
                            "About ${SizeFormat.format(ui.markedBytes)} could be freed",
                            style = MaterialTheme.typography.headlineSmall,
                            color = DeepTeal,
                            fontWeight = FontWeight.ExtraBold,
                        )
                        Gap(6.dp)
                        Text(
                            "Nothing has been deleted yet. The size is an estimate from the phone's photo list.",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSoft,
                        )
                    }
                }

                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                    item {
                        InfoCard(container = DangerSoft) {
                            Text(
                                "Delete needs Android 11 or newer",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                            Gap(4.dp)
                            Text(
                                "This Android version cannot show the safe batch delete dialog. Please delete these marked photos in the phone's Gallery instead.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                    }
                }

                items(marked, key = { it.mediaId }) { photo ->
                    ReviewRow(photo)
                }
            }
        }
    }
}

@Composable
private fun ReviewRow(photo: PhotoEntity) {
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
            Thumbnail(photo = photo, size = 68.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    photo.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${formatDate(photo.dateTakenMs)} • ${SizeFormat.format(photo.sizeBytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSoft,
                )
                Gap(4.dp)
                Pill("Marked for delete", DangerSoft, Danger)
            }
        }
    }
}
