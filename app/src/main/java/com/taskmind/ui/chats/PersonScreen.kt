@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.taskmind.ui.chats

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import kotlinx.coroutines.launch
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.taskmind.contacts.ContactLookup
import com.taskmind.data.db.entity.TaskEntity
import com.taskmind.data.memory.MemoryStore
import com.taskmind.ui.components.DateFormats
import com.taskmind.ui.design.PersonBadge
import com.taskmind.ui.design.Radius
import com.taskmind.ui.design.SectionHeader
import com.taskmind.ui.design.Space
import com.taskmind.ui.design.personColors
import com.taskmind.ui.design.taskMeta

/**
 * One person (v1.32, redrawn in v1.39): what is open between you, your calls
 * and your chat with them, on one page. Opened from People, a task, or the
 * call briefing. Read on the phone; nothing is sent.
 */
@Composable
fun PersonScreen(
    viewModel: ChatsViewModel,
    name: String,
    onBack: () -> Unit,
    onOpenTask: (String) -> Unit,
    onSearchChat: (String) -> Unit,
    onAskTwin: (String) -> Unit,
    /** v1.41: a call on the page opens the Calls screen. */
    onOpenCalls: () -> Unit = {},
    /** v1.42: what swiping a task here does, with undo; null turns swipe off. */
    tasks: com.taskmind.ui.tasks.TaskListViewModel? = null,
) {
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val ui by viewModel.person.collectAsStateWithLifecycle()
    val priorities by viewModel.priorityChats.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(name) { viewModel.loadPerson(name) }
    // The chat's own spelling when the history has it: that is what notifications carry.
    val priorityName = ui.chat?.chat ?: name
    val isPriority = priorities.any { it.equals(priorityName, ignoreCase = true) || it.equals(name, ignoreCase = true) }
    val (tint, ink) = personColors(name)

    // v1.42: the same swipes as Today and Tasks, from the same setting.
    val uiPrefs = androidx.compose.runtime.remember(context) { com.taskmind.prefs.UiPreferences(context) }
    val swipes by uiPrefs.state.collectAsStateWithLifecycle(initialValue = com.taskmind.prefs.UiPreferences.State())
    val snackbar = androidx.compose.runtime.remember { androidx.compose.material3.SnackbarHostState() }
    val undoFlow = androidx.compose.runtime.remember(tasks) { tasks?.undo ?: kotlinx.coroutines.flow.MutableStateFlow<com.taskmind.ui.tasks.UndoAction?>(null) }
    val undo by undoFlow.collectAsStateWithLifecycle()
    LaunchedEffect(undo) {
        val action = undo ?: return@LaunchedEffect
        val result = snackbar.showSnackbar(action.message, actionLabel = "Undo", withDismissAction = true)
        if (result == androidx.compose.material3.SnackbarResult.ActionPerformed) tasks?.runUndo(action) else tasks?.consumeUndo()
    }
    val swipeRight = if (tasks == null) com.taskmind.prefs.UiPreferences.SwipeAction.NONE else swipes.swipeRight
    val swipeLeft = if (tasks == null) com.taskmind.prefs.UiPreferences.SwipeAction.NONE else swipes.swipeLeft
    val onSwipe: (TaskEntity, com.taskmind.prefs.UiPreferences.SwipeAction) -> Unit = { task, action -> tasks?.runSwipe(task, action) }

    Scaffold(snackbarHost = { androidx.compose.material3.SnackbarHost(snackbar) }) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            state = listState,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = Space.breath),
        ) {
            item(key = "head") {
                Surface(
                    color = tint,
                    contentColor = ink,
                    shape = RoundedCornerShape(bottomStart = Radius.sheet, bottomEnd = Radius.sheet),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        Modifier.padding(start = Space.tight, end = Space.edge, bottom = Space.edge + Space.tight),
                        verticalArrangement = Arrangement.spacedBy(Space.step),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = onBack) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                            }
                            Spacer(Modifier.weight(1f))
                            FilterChip(
                                selected = isPriority,
                                onClick = {
                                    val on = !isPriority
                                    viewModel.setPriority(priorityName, on)
                                    if (!on && !priorityName.equals(name, ignoreCase = true)) viewModel.setPriority(name, false)
                                },
                                label = { Text(if (isPriority) "Priority" else "Make priority") },
                            )
                        }
                        Row(
                            Modifier.padding(start = Space.step),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PersonBadge(name, size = 64.dp)
                            Spacer(Modifier.width(Space.edge))
                            Column {
                                Text(name, style = MaterialTheme.typography.headlineLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                val last = listOfNotNull(ui.calls.firstOrNull()?.at, ui.chat?.last).maxOrNull()
                                last?.let {
                                    Text(
                                        "Last in touch " + DateFormats.due(it).replaceFirstChar { c -> c.lowercase() },
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                            }
                        }
                        if (isPriority) {
                            Text(
                                "Their tasks go straight onto your list at High priority and alert you at once.",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(start = Space.step),
                            )
                        }
                        Row(
                            Modifier.padding(start = Space.step),
                            horizontalArrangement = Arrangement.spacedBy(Space.snug),
                        ) {
                            val pill = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest, contentColor = MaterialTheme.colorScheme.onSurface)
                            ui.number?.let { number ->
                                Button(onClick = { ContactLookup.dial(context, number) }, colors = pill) { Text("Call") }
                                Button(onClick = { ContactLookup.whatsapp(context, number) }, colors = pill) { Text("WhatsApp") }
                            }
                            Button(
                                onClick = { onAskTwin("What is going on with $name? What do I owe them and what do they owe me?") },
                                colors = pill,
                            ) { Text("Ask") }
                        }
                    }
                }
            }

            item(key = "tiles") {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Space.edge)
                        .padding(top = Space.edge),
                    horizontalArrangement = Arrangement.spacedBy(Space.step),
                ) {
                    // Each tile jumps to its list (v1.41).
                    Tile(
                        count = ui.youOwe.size,
                        label = "You owe them",
                        container = MaterialTheme.colorScheme.primaryContainer,
                        content = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.weight(1f),
                        onClick = { if (ui.youOwe.isNotEmpty()) scope.launch { listState.animateScrollToItem(2) } },
                    )
                    Tile(
                        count = ui.theyOwe.size,
                        label = "They owe you",
                        container = MaterialTheme.colorScheme.tertiaryContainer,
                        content = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            if (ui.theyOwe.isNotEmpty()) scope.launch { listState.animateScrollToItem(if (ui.youOwe.isNotEmpty()) 4 else 2) }
                        },
                    )
                }
            }

            if (ui.youOwe.isNotEmpty()) {
                item(key = "owe-head") { SectionHeader(title = "You owe") }
                item(key = "owe") { TaskGroup(ui.youOwe, onOpenTask, swipeRight, swipeLeft, onSwipe) }
            }
            if (ui.theyOwe.isNotEmpty()) {
                item(key = "owed-head") { SectionHeader(title = "They owe you") }
                item(key = "owed") { TaskGroup(ui.theyOwe, onOpenTask, swipeRight, swipeLeft, onSwipe) }
            }
            if (ui.youOwe.isEmpty() && ui.theyOwe.isEmpty()) {
                item(key = "none") { Quiet("Nothing open between you.") }
            }

            if (ui.calls.isNotEmpty()) {
                item(key = "calls-head") { SectionHeader(title = "Calls", note = "last 30 days") }
                item(key = "calls") {
                    Surface(
                        shape = RoundedCornerShape(Radius.card),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = Space.edge),
                    ) {
                        Column(Modifier.padding(Space.edge), verticalArrangement = Arrangement.spacedBy(Space.step)) {
                            ui.calls.forEachIndexed { i, call ->
                                if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                Column(
                                    Modifier.fillMaxWidth().clickable(onClickLabel = "Open calls", onClick = onOpenCalls),
                                    verticalArrangement = Arrangement.spacedBy(Space.hair),
                                ) {
                                    Text(
                                        listOfNotNull(
                                            "Call",
                                            DateFormats.dueLong(call.at),
                                            call.seconds?.takeIf { it > 0 }?.let { s -> if (s < 60) "${s}s" else "${s / 60} min" },
                                        ).joinToString(" · "),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    Text(call.summary, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                }
            }

            item(key = "chat-head") {
                SectionHeader(
                    title = "Chat",
                    action = ui.chat?.let { "Search" },
                    onAction = { ui.chat?.let { onSearchChat(it.chat) } },
                )
            }
            when {
                ui.loading -> item(key = "chat-loading") { Quiet("Looking in your chats...") }
                ui.chats.isEmpty() -> item(key = "chat-none") {
                    Quiet(
                        "No chat named like \"$name\" in your memory. Import your WhatsApp history, " +
                            "or the name in the chat may be spelled differently.",
                    )
                }
                else -> {
                    if (ui.chats.size > 1) {
                        item(key = "chat-pick") {
                            Row(
                                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Space.edge),
                                horizontalArrangement = Arrangement.spacedBy(Space.snug),
                            ) {
                                ui.chats.forEach { c ->
                                    FilterChip(selected = c == ui.chat, onClick = { viewModel.pickChat(c) }, label = { Text(c.chat) })
                                }
                            }
                        }
                    }
                    ui.chat?.let { c -> item(key = "chat-facts") { ChatFacts(c) } }
                    items(ui.recent.reversed()) { m ->
                        Column(Modifier.padding(horizontal = Space.step, vertical = 3.dp)) { Bubble(m) }
                    }
                    ui.chat?.let { c ->
                        if (ui.recent.isNotEmpty()) {
                            item(key = "chat-more") {
                                TextButton(onClick = { onSearchChat(c.chat) }, modifier = Modifier.padding(horizontal = Space.snug)) {
                                    Text("Search the whole chat")
                                }
                            }
                        }
                    }
                }
            }
            item(key = "end") { Spacer(Modifier.height(Space.section)) }
        }
    }
}

@Composable
private fun Tile(count: Int, label: String, container: Color, content: Color, modifier: Modifier = Modifier, onClick: () -> Unit = {}) {
    Surface(onClick = onClick, color = container, contentColor = content, shape = RoundedCornerShape(Radius.card), modifier = modifier) {
        Column(Modifier.padding(Space.edge)) {
            Text("$count", style = MaterialTheme.typography.displaySmall)
            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun TaskGroup(
    tasks: List<TaskEntity>,
    onOpenTask: (String) -> Unit,
    swipeRight: com.taskmind.prefs.UiPreferences.SwipeAction = com.taskmind.prefs.UiPreferences.SwipeAction.NONE,
    swipeLeft: com.taskmind.prefs.UiPreferences.SwipeAction = com.taskmind.prefs.UiPreferences.SwipeAction.NONE,
    onSwipe: (TaskEntity, com.taskmind.prefs.UiPreferences.SwipeAction) -> Unit = { _, _ -> },
) {
    Surface(
        shape = RoundedCornerShape(Radius.card),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = Modifier.fillMaxWidth().padding(horizontal = Space.edge),
    ) {
        Column {
            tasks.forEachIndexed { i, task ->
                if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.surfaceContainer)
                androidx.compose.runtime.key(task.id) {
                com.taskmind.ui.tasks.SwipeableTaskRow(
                    rightAction = swipeRight,
                    leftAction = swipeLeft,
                    enabled = true,
                    onAction = { action -> onSwipe(task, action) },
                    inset = androidx.compose.foundation.layout.PaddingValues(0.dp),
                    corner = 0.dp,
                ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        // Opaque, so the swipe colour shows only where the row has moved away.
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                        .clickable { onOpenTask(task.id) }
                        .heightIn(min = 56.dp)
                        .padding(horizontal = Space.edge, vertical = Space.snug + 2.dp),
                    verticalArrangement = Arrangement.spacedBy(Space.hair),
                ) {
                    Text(task.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val meta = taskMeta(task)
                    if (meta.isNotBlank()) {
                        Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                }
                }
            }
        }
    }
}

@Composable
private fun ChatFacts(c: MemoryStore.ChatInfo) {
    val years = ((c.last - c.first) / (365.25 * 24 * 60 * 60 * 1000)).toInt()
    Text(
        "${c.messages} messages (${c.mine} from you), since ${dateOf(c.first)}" +
            (if (years >= 1) " - $years year${if (years == 1) "" else "s"}" else "") +
            ". Last on ${dateOf(c.last)}. The newest are below.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = Space.edge + Space.tight, vertical = 6.dp),
    )
}

@Composable
private fun Quiet(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = Space.edge + Space.tight, vertical = 6.dp),
    )
}
