package com.mangotini.declutter.ui

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mangotini.declutter.analysis.SizeFormat
import com.mangotini.declutter.data.Decision
import com.mangotini.declutter.ui.theme.Cream
import com.mangotini.declutter.ui.theme.CreamDeep
import com.mangotini.declutter.ui.theme.Danger
import com.mangotini.declutter.ui.theme.DangerSoft
import com.mangotini.declutter.ui.theme.DeepTeal
import com.mangotini.declutter.ui.theme.InkSoft
import com.mangotini.declutter.ui.theme.TealSoft
import kotlin.math.roundToInt

@Composable
fun DeckScreen(
    viewModel: AppViewModel,
    onBack: () -> Unit,
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val deck = ui.deck
    val title = when {
        deck.request?.section == SectionKind.DUPLICATES && deck.request.groupKey != null -> "Duplicate group"
        deck.request != null -> deck.request.section.title
        else -> "Swipe photos"
    }
    val screenBack: () -> Unit = {
        viewModel.closeDeck()
        onBack()
    }

    Scaffold(
        containerColor = Cream,
        topBar = { BackTopBar(title = title, onBack = screenBack) },
    ) { padding ->
        Box(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
        ) {
            val current = deck.current
            when {
                deck.request == null -> {
                    MessagePanel(
                        title = "Nothing to review",
                        text = "Go back and choose a section to start swiping.",
                        onBack = screenBack,
                    )
                }
                deck.items.isEmpty() -> {
                    MessagePanel(
                        title = "Nothing to review here",
                        text = "This section has no photos to swipe right now. You can go back and choose another section.",
                        onBack = screenBack,
                    )
                }
                current == null && deck.isFinished -> {
                    FinishedPanel(
                        keotCount = deck.items.count { ui.marks[it.mediaId] == Decision.KEEP },
                        deleteCount = deck.items.count { ui.marks[it.mediaId] == Decision.DELETE },
                        deleteBytes = deck.items.filter { ui.marks[it.mediaId] == Decision.DELETE }.sumOf { it.sizeBytes },
                        canUndo = deck.history.isNotEmpty(),
                        onUndo = viewModel::undoDeck,
                        onBack = screenBack,
                        onReviewMarked = {
                            viewModel.closeDeck()
                            onBack()
                        },
                    )
                }
                current != null -> {
                    val density = LocalDensity.current
                    val threshold = with(density) { 82.dp.toPx() }
                    var offsetX by remember(current.mediaId) { mutableFloatStateOf(0f) }
                    val choose: (Decision) -> Unit = { decision ->
                        offsetX = 0f
                        viewModel.chooseInDeck(decision)
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        LinearProgressIndicator(
                            progress = { (deck.index + 1f) / deck.items.size.toFloat() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "Photo ${deck.index + 1} of ${deck.items.size}",
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("deck_progress"),
                            )
                            Text(
                                formatDate(current.dateTakenMs),
                                style = MaterialTheme.typography.bodySmall,
                                color = InkSoft,
                            )
                        }

                        Card(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .graphicsLayer {
                                    translationX = offsetX
                                    rotationZ = offsetX / 48f
                                }
                                .pointerInput(current.mediaId) {
                                    detectDragGestures(
                                        onDrag = { change, drag ->
                                            change.consume()
                                            offsetX += drag.x
                                        },
                                        onDragEnd = {
                                            val decision = when {
                                                offsetX <= -threshold -> Decision.DELETE
                                                offsetX >= threshold -> Decision.KEEP
                                                else -> null
                                            }
                                            if (decision != null) choose(decision) else offsetX = 0f
                                        },
                                        onDragCancel = { offsetX = 0f },
                                    )
                                }
                                .testTag("deck_card"),
                            shape = RoundedCornerShape(28.dp),
                            colors = CardDefaults.cardColors(containerColor = CreamDeep),
                            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                        ) {
                            Box(modifier = Modifier.fillMaxSize()) {
                                PhotoImage(
                                    uri = current.uri,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(6.dp),
                                    maxSize = 1024,
                                    contentScale = ContentScale.Fit,
                                    contentDescription = current.displayName,
                                )
                                if (offsetX < -28f) {
                                    Pill(
                                        text = "MARK FOR DELETE",
                                        background = DangerSoft,
                                        foreground = Danger,
                                        modifier = Modifier
                                            .align(Alignment.TopStart)
                                            .padding(14.dp),
                                    )
                                }
                                if (offsetX > 28f) {
                                    Pill(
                                        text = "KEEP",
                                        background = TealSoft,
                                        foreground = DeepTeal,
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(14.dp),
                                    )
                                }
                            }
                        }

                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                current.displayName,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                            )
                            Text(
                                buildString {
                                    append("${SizeFormat.format(current.sizeBytes)} • ${current.width} × ${current.height}")
                                    if (current.isLikelyBlurry) {
                                        append(" • Sharpness ${(current.sharpness ?: 0.0).roundToInt()} (likely blurry)")
                                    }
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = InkSoft,
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(
                                onClick = { choose(Decision.DELETE) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(56.dp)
                                    .testTag("deck_delete"),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Danger),
                                shape = RoundedCornerShape(18.dp),
                            ) {
                                Text("Mark for delete", fontWeight = FontWeight.Bold)
                            }
                            Button(
                                onClick = { choose(Decision.KEEP) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(56.dp)
                                    .testTag("deck_keep"),
                                colors = ButtonDefaults.buttonColors(containerColor = DeepTeal),
                                shape = RoundedCornerShape(18.dp),
                            ) {
                                Text("Keep", fontWeight = FontWeight.Bold)
                            }
                        }
                        TextButton(
                            onClick = viewModel::undoDeck,
                            enabled = deck.history.isNotEmpty(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("deck_undo"),
                        ) {
                            Text("Undo")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FinishedPanel(
    keotCount: Int,
    deleteCount: Int,
    deleteBytes: Long,
    canUndo: Boolean,
    onUndo: () -> Unit,
    onBack: () -> Unit,
    onReviewMarked: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("All done for this deck", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Gap(8.dp)
        Text(
            "$keotCount kept • $deleteCount marked for delete" + if (deleteCount > 0) " (${SizeFormat.format(deleteBytes)})" else "",
            style = MaterialTheme.typography.bodyLarge,
            color = InkSoft,
            textAlign = TextAlign.Center,
        )
        Gap(18.dp)
        Button(
            onClick = onBack,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
        ) {
            Text("Back to the list")
        }
        if (deleteCount > 0) {
            Gap(8.dp)
            OutlinedButton(
                onClick = onReviewMarked,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Go back")
            }
        }
        if (canUndo) {
            Gap(8.dp)
            TextButton(onClick = onUndo, modifier = Modifier.testTag("deck_undo")) {
                Text("Undo last choice")
            }
        }
    }
}

@Composable
private fun MessagePanel(title: String, text: String, onBack: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Gap(8.dp)
        Text(text, style = MaterialTheme.typography.bodyLarge, color = InkSoft, textAlign = TextAlign.Center)
        Gap(18.dp)
        Button(onClick = onBack, modifier = Modifier.fillMaxWidth()) {
            Text("Go back")
        }
    }
}
