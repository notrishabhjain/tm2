@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.taskmind.ui.people

import androidx.compose.material3.IconButton
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.taskmind.core.Standing
import com.taskmind.ui.chats.ChatsViewModel
import com.taskmind.ui.design.PersonBadge
import com.taskmind.ui.design.Pill
import com.taskmind.ui.design.PlainButton
import com.taskmind.ui.design.Radius
import com.taskmind.ui.design.SectionHeader
import com.taskmind.ui.design.Space
import com.taskmind.ui.tasks.TaskListViewModel
import com.taskmind.ui.tasks.TaskView

/**
 * People (v1.39): everyone with something open between you, with what you
 * owe them and what they owe you, and your priority people on top. A tap
 * opens their page: tasks, calls and chat together.
 */
@Composable
fun PeopleScreen(
    tasks: TaskListViewModel,
    chats: ChatsViewModel,
    onBack: () -> Unit,
    onOpenPerson: (String) -> Unit,
    onSearchChats: () -> Unit,
) {
    val state by tasks.state.collectAsStateWithLifecycle()
    val priorities by chats.priorityChats.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { if (state.view != TaskView.PEOPLE) tasks.setView(TaskView.PEOPLE) }

    Scaffold { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(bottom = Space.listBottom),
        ) {
            item(key = "head") {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = Space.tight, end = Space.edge, top = Space.edge),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Who you owe, and who owes you",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text("People", style = MaterialTheme.typography.displaySmall)
                    }
                    PlainButton(onClick = onSearchChats) {
                        Icon(Icons.Outlined.Search, contentDescription = null)
                        Spacer(Modifier.width(Space.tight))
                        Text("Chats")
                    }
                }
            }

            if (priorities.isNotEmpty()) {
                item(key = "prio-head") { SectionHeader(title = "Priority", note = "${priorities.size}") }
                item(key = "prio") {
                    FlowRow(
                        Modifier.padding(horizontal = Space.edge),
                        horizontalArrangement = Arrangement.spacedBy(Space.snug),
                        verticalArrangement = Arrangement.spacedBy(Space.snug),
                    ) {
                        priorities.sortedBy { it.lowercase() }.forEach { name ->
                            Surface(
                                onClick = { onOpenPerson(name) },
                                shape = RoundedCornerShape(Radius.pill),
                                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            ) {
                                Row(
                                    Modifier.padding(start = Space.tight, end = Space.step, top = Space.tight, bottom = Space.tight),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    PersonBadge(name, size = 32.dp)
                                    Spacer(Modifier.width(Space.snug))
                                    Text(name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }

            item(key = "open-head") {
                SectionHeader(title = "Open between you", note = if (state.people.isEmpty()) null else "${state.people.size}")
            }
            if (state.people.isEmpty()) {
                item(key = "empty") {
                    Text(
                        "Nobody yet. When a message, call or email leaves something open between you and someone, they appear here.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = Space.edge + Space.tight),
                    )
                }
            } else {
                item(key = "people") {
                    Surface(
                        shape = RoundedCornerShape(Radius.card),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = Space.edge),
                    ) {
                        Column {
                            state.people.forEachIndexed { i, person ->
                                if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                PersonLine(person, onClick = { onOpenPerson(person.name) })
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonLine(person: Standing.Person, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = com.taskmind.ui.design.Touch.row)
            .padding(horizontal = Space.step, vertical = Space.snug),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PersonBadge(person.name, size = 40.dp)
        Spacer(Modifier.width(Space.step))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.hair)) {
            Text(person.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            person.next?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FlowRow(
                Modifier.padding(top = Space.tight),
                horizontalArrangement = Arrangement.spacedBy(Space.snug),
                verticalArrangement = Arrangement.spacedBy(Space.tight),
            ) {
                if (person.youOwe > 0) {
                    Pill("You owe ${person.youOwe}", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
                }
                if (person.theyOwe > 0) {
                    Pill("Owes you ${person.theyOwe}", MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
                }
            }
        }
    }
}
