package com.taskmind.ui.today

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.taskmind.data.db.entity.TaskEntity
import com.taskmind.intake.AlertCopy
import com.taskmind.ui.components.DateFormats
import com.taskmind.ui.design.PersonBadge
import com.taskmind.ui.design.PlainButton
import com.taskmind.ui.design.Radius
import com.taskmind.ui.design.Space
import com.taskmind.ui.design.taskMeta

/**
 * One of your tasks: its own white row, joined to its neighbours, so it can
 * be swiped, long-pressed to select, and ticked off (or, under Done, unticked).
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun DayRow(
    task: TaskEntity,
    first: Boolean,
    last: Boolean,
    selected: Boolean,
    selectionMode: Boolean,
    onOpen: () -> Unit,
    onLongClick: () -> Unit,
    onDone: () -> Unit,
    onOpenPerson: (String) -> Unit,
    done: Boolean = false,
) {
    val late = !done && task.dueAt?.let { DateFormats.isOverdue(it) } == true
    val outer = Radius.card
    val inner = Radius.inner
    val shape = RoundedCornerShape(
        topStart = if (first) outer else inner,
        topEnd = if (first) outer else inner,
        bottomStart = if (last) outer else inner,
        bottomEnd = if (last) outer else inner,
    )
    val person = AlertCopy.from(task.sourceType, task.sourceLabel)?.takeIf { !it.contains(" in ") }
    Surface(
        shape = shape,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.edge)
            .padding(bottom = Space.seam)
            .clip(shape)
            .combinedClickable(onClick = onOpen, onLongClick = onLongClick, onLongClickLabel = "Select"),
    ) {
        Row(
            Modifier
                .heightIn(min = com.taskmind.ui.design.Touch.row)
                .padding(start = Space.tight, end = Space.edge),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(enabled = !selectionMode, onClickLabel = if (done) "Reopen" else "Mark done", role = Role.Checkbox, onClick = onDone),
                contentAlignment = Alignment.Center,
            ) {
                if (done) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = "Done", tint = MaterialTheme.colorScheme.primary)
                } else {
                    Box(
                        Modifier
                            .size(24.dp)
                            .border(2.dp, if (late) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline, CircleShape),
                    )
                }
            }
            Column(Modifier.weight(1f).padding(vertical = Space.snug)) {
                Text(task.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                val meta = taskMeta(task)
                if (meta.isNotBlank()) {
                    Text(
                        meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (late) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (person != null && !selectionMode) {
                // Their badge opens their page: what else is open with them.
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(onClickLabel = "Open $person") { onOpenPerson(person) },
                    contentAlignment = Alignment.Center,
                ) {
                    PersonBadge(person, size = 32.dp)
                }
            }
        }
    }
}

/** One promise owed to you: what, since when, and the two things to do about it. */
@Composable
internal fun WaitingCard(
    task: TaskEntity,
    onOpen: () -> Unit,
    onNudge: () -> Unit,
    onReceived: () -> Unit,
    onOpenPerson: (String) -> Unit = {},
) {
    val who = AlertCopy.from(task.sourceType, task.sourceLabel)
    val person = who?.takeIf { !it.contains(" in ") }
    val late = task.dueAt?.let { DateFormats.isOverdue(it) } == true
    Surface(
        onClick = onOpen,
        shape = RoundedCornerShape(Radius.card),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.edge, vertical = Space.tight),
    ) {
        Column(Modifier.padding(Space.edge), verticalArrangement = Arrangement.spacedBy(Space.snug)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(task.title, style = MaterialTheme.typography.titleMedium)
                    Text(
                        taskMeta(task).ifBlank { "Promised to you" },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (late) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (person != null) {
                    Box(
                        Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .clickable(onClickLabel = "Open $person") { onOpenPerson(person) },
                        contentAlignment = Alignment.Center,
                    ) {
                        PersonBadge(person, size = 36.dp)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Space.snug)) {
                PlainButton(onClick = onNudge, modifier = Modifier.weight(1f)) { Text("Nudge") }
                PlainButton(onClick = onReceived, modifier = Modifier.weight(1f)) { Text("Received") }
            }
        }
    }
}
