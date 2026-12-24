@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.taskmind.ui.capture

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.taskmind.core.Missed
import com.taskmind.core.RelativeTime
import com.taskmind.ui.components.DateFormats
import com.taskmind.ui.components.EmptyState
import com.taskmind.ui.design.PersonBadge
import com.taskmind.ui.design.Radius
import com.taskmind.ui.design.Space

/**
 * The evening list of messages that were read and not made tasks (v1.50). One
 * tap adds one; leaving the rest alone is a fine answer.
 */
@Composable
fun MissedScreen(viewModel: MissedViewModel, onBack: () -> Unit, onOpenAll: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(state.message) {
        val text = state.message ?: return@LaunchedEffect
        snackbar.showSnackbar(text)
        viewModel.clearMessage()
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("Did I miss anything?") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    if (state.picks.isNotEmpty()) TextButton(onClick = viewModel::dismissAll) { Text("None of these") }
                },
            )
        },
    ) { padding ->
        if (state.loading) return@Scaffold
        if (state.picks.isEmpty()) {
            Column(Modifier.padding(padding).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                EmptyState(
                    title = "Nothing missed",
                    body = "No message from the last day looks like a task you do not have.",
                    icon = Icons.Outlined.Inbox,
                )
                TextButton(onClick = onOpenAll) { Text("See every message") }
            }
            return@Scaffold
        }
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(bottom = Space.listBottom)) {
            item(key = "intro") {
                Text(
                    "Read in the last day and not made tasks. Add any that should have been.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = Space.edge + Space.tight, vertical = Space.snug),
                )
            }
            items(state.picks, key = { it.message.id }) { pick ->
                MissedRow(pick, onAdd = { viewModel.add(pick) }, onDismiss = { viewModel.dismiss(pick) })
            }
            item(key = "all") {
                TextButton(onClick = onOpenAll, modifier = Modifier.padding(horizontal = Space.snug)) { Text("See every message") }
            }
        }
    }
}

@Composable
private fun MissedRow(pick: Missed.Pick, onAdd: () -> Unit, onDismiss: () -> Unit) {
    val m = pick.message
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        shape = RoundedCornerShape(Radius.card),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = Modifier.fillMaxWidth().padding(horizontal = Space.edge, vertical = Space.tight),
    ) {
        Column(
            Modifier.padding(start = Space.edge, end = Space.edge, top = Space.step, bottom = Space.snug),
            verticalArrangement = Arrangement.spacedBy(Space.tight),
        ) {
            Text(pick.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                PersonBadge(m.sender, size = 18.dp)
                Spacer(Modifier.width(Space.tight))
                Text(
                    listOfNotNull(
                        m.sender + (m.group?.let { " in $it" } ?: ""),
                        RelativeTime.ago(m.at, System.currentTimeMillis()),
                        pick.dueAt?.let { "due " + DateFormats.due(it) },
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium,
                    color = quiet,
                )
            }
            Text("\"${m.text.trim()}\"", style = MaterialTheme.typography.bodySmall, fontStyle = FontStyle.Italic, color = quiet)
            Row(horizontalArrangement = Arrangement.spacedBy(Space.snug)) {
                FilledTonalButton(onClick = onAdd) { Text("Add") }
                TextButton(onClick = onDismiss) { Text("Not a task") }
            }
        }
    }
}
