package com.taskmind.ui.waiting

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.taskmind.ui.design.Radius
import com.taskmind.ui.design.Space
import com.taskmind.ui.tasks.TaskListViewModel
import com.taskmind.ui.today.WaitingCard

/** The Waiting tab (v1.55): what others owe you, and nothing else. */
@Composable
fun WaitingScreen(
    viewModel: TaskListViewModel,
    onOpenTask: (String) -> Unit,
    onNudge: (String) -> Unit,
    onOpenPerson: (String) -> Unit,
) {
    val waiting by viewModel.waiting.collectAsStateWithLifecycle()
    val undo by viewModel.undo.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val uiPrefs = remember(context) { com.taskmind.prefs.UiPreferences(context) }
    val ui by uiPrefs.state.collectAsStateWithLifecycle(initialValue = com.taskmind.prefs.UiPreferences.State())
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(undo) {
        val action = undo ?: return@LaunchedEffect
        val result = snackbar.showSnackbar(action.message, actionLabel = "Undo", withDismissAction = true)
        if (result == SnackbarResult.ActionPerformed) viewModel.runUndo(action) else viewModel.consumeUndo()
    }

    Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = Space.listBottom),
        ) {
            item(key = "head") {
                Text(
                    "Waiting on others",
                    style = MaterialTheme.typography.displaySmall,
                    modifier = Modifier.padding(start = Space.edge + Space.tight, end = Space.edge, top = Space.edge, bottom = Space.snug),
                )
            }
            if (waiting.isEmpty()) {
                item(key = "empty") {
                    Text(
                        "Nobody owes you anything. When someone promises you something, it shows up here so you can chase it.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = Space.edge + Space.tight, vertical = Space.step),
                    )
                }
            }
            items(waiting, key = { it.id }) { task ->
                com.taskmind.ui.tasks.SwipeableTaskRow(
                    rightAction = ui.swipeRight,
                    leftAction = ui.swipeLeft,
                    enabled = true,
                    onAction = { action -> viewModel.runSwipe(task, action) },
                    inset = PaddingValues(horizontal = Space.edge, vertical = Space.tight),
                    corner = Radius.card,
                ) {
                    WaitingCard(
                        task = task,
                        onOpen = { onOpenTask(task.id) },
                        onNudge = { onNudge(task.id) },
                        onReceived = { viewModel.complete(task) },
                        onOpenPerson = onOpenPerson,
                    )
                }
            }
        }
    }
}
