package com.mangotini.declutter.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mangotini.declutter.ui.theme.Cream
import com.mangotini.declutter.ui.theme.CreamDeep
import com.mangotini.declutter.ui.theme.InkSoft
import com.mangotini.declutter.ui.theme.MangoSoft
import com.mangotini.declutter.update.Changelog
import com.mangotini.declutter.update.ChangelogEntry

@Composable
fun WhatsNewScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val entries = remember { Changelog.loadBundled(context) }

    Scaffold(
        containerColor = Cream,
        topBar = { BackTopBar(title = "What's new", onBack = onBack) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (entries.isEmpty()) {
                item {
                    InfoCard {
                        Text("No release notes found", style = MaterialTheme.typography.titleMedium)
                    }
                }
            } else {
                items(entries, key = { it.version }) { entry -> ChangelogCard(entry) }
            }
        }
    }
}

@Composable
private fun ChangelogCard(entry: ChangelogEntry) {
    InfoCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("Version ${entry.version}", style = MaterialTheme.typography.titleLarge)
            if (entry.date.isNotBlank()) {
                Surface(shape = RoundedCornerShape(50), color = MangoSoft) {
                    Text(
                        entry.date,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        }
        entry.sections.forEach { section ->
            Gap(12.dp)
            Text(section.title, style = MaterialTheme.typography.titleSmall, color = InkSoft)
            Gap(4.dp)
            section.items.forEach { item ->
                Row(modifier = Modifier.padding(vertical = 3.dp)) {
                    Box(modifier = Modifier.padding(top = 7.dp, end = 8.dp)) {
                        Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.secondary) {
                            Box(modifier = Modifier.padding(3.dp))
                        }
                    }
                    Text(item, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}
