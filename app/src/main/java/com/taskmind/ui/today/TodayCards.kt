@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.taskmind.ui.today

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.taskmind.core.Ownership
import com.taskmind.core.WaitingOn
import com.taskmind.data.db.entity.TaskEntity
import com.taskmind.intake.AlertCopy
import com.taskmind.ui.components.DateFormats
import com.taskmind.ui.design.PersonBadge
import com.taskmind.ui.design.Pill
import com.taskmind.ui.design.Radius
import com.taskmind.ui.design.Space
import com.taskmind.ui.design.captureLine
import com.taskmind.ui.design.taskMeta

/**
 * The newest captured task, on top of the ones behind it. Who said it and
 * where, their words, and the three answers: on the list, theirs, not a task.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DecideCard(
    task: TaskEntity,
    behind: Int,
    onOpen: () -> Unit,
    onAdd: () -> Unit,
    onOwner: (mine: Boolean) -> Unit,
    onDrop: () -> Unit,
    onOpenPerson: (String) -> Unit = {},
    /** v1.42: swipe right to keep it, left for "Not a task". */
    swipeEnabled: Boolean = true,
) {
    val theirs = WaitingOn.matches(task.title, task.tags)
    val who = AlertCopy.from(task.sourceType, task.sourceLabel)
    // Only a one-to-one source has a person page to open.
    val person = who?.takeIf { !it.contains(" in ") }
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.edge),
    ) {
        // The cards waiting behind this one, peeking out underneath.
        if (behind >= 2) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = Space.section)
                    .height(32.dp)
                    .clip(RoundedCornerShape(Radius.card))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            )
        }
        if (behind >= 1) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .offset(y = (-7).dp)
                    .fillMaxWidth()
                    .padding(horizontal = Space.step)
                    .height(32.dp)
                    .clip(RoundedCornerShape(Radius.card))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            )
        }
        // v1.42: swipe the card right to keep it, left when it is not a task.
        com.taskmind.ui.tasks.SwipeRow(
            right = com.taskmind.ui.tasks.Swipe(
                label = if (theirs) "Keep" else "Add to list",
                icon = Icons.Filled.Check,
                tone = com.taskmind.ui.tasks.Swipe.Tone.POSITIVE,
                act = onAdd,
            ),
            left = com.taskmind.ui.tasks.Swipe(
                label = "Not a task",
                icon = Icons.Outlined.Delete,
                tone = com.taskmind.ui.tasks.Swipe.Tone.DESTRUCTIVE,
                act = onDrop,
            ),
            enabled = swipeEnabled,
            inset = PaddingValues(bottom = if (behind > 0) 14.dp else 0.dp),
            corner = Radius.card,
        ) {
        Surface(
            onClick = onOpen,
            shape = RoundedCornerShape(Radius.card),
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            shadowElevation = 2.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = if (behind > 0) 14.dp else 0.dp),
        ) {
            Column(Modifier.padding(Space.edge), verticalArrangement = Arrangement.spacedBy(Space.snug + 2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(Radius.chip))
                        .clickable(enabled = person != null, onClickLabel = "Open $who") { person?.let(onOpenPerson) },
                ) {
                    if (who != null) {
                        PersonBadge(who, size = 28.dp)
                        Spacer(Modifier.width(Space.snug))
                        Text(who, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        Text(
                            " · " + captureLine(task),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    } else {
                        Text(captureLine(task), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Text(task.title, style = MaterialTheme.typography.titleLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
                task.evidence?.takeIf { it.isNotBlank() }?.let { words ->
                    Text(
                        "“${words.take(200)}”",
                        style = MaterialTheme.typography.bodyMedium,
                        fontStyle = FontStyle.Italic,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    task.dueAt?.let {
                        val late = DateFormats.isOverdue(it)
                        Pill(
                            "Due " + DateFormats.due(it).replaceFirstChar { c -> c.lowercase() },
                            container = if (late) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
                            content = if (late) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.clickable(onClickLabel = "Change the date", onClick = onOpen),
                        )
                    }
                    if (theirs) {
                        Pill(
                            "They do it",
                            MaterialTheme.colorScheme.tertiaryContainer,
                            MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.clickable(onClickLabel = "It is mine") { onOwner(true) },
                        )
                    }
                    if (Ownership.isUnclear(task.notes)) {
                        Pill(
                            "Not sure who does it",
                            MaterialTheme.colorScheme.tertiaryContainer,
                            MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.clickable(onClickLabel = "Open it", onClick = onOpen),
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(Space.snug), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = onAdd, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                        Text(if (theirs) "Keep" else "Add to list", maxLines = 1)
                    }
                    FilledTonalButton(onClick = { onOwner(theirs) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                        Text(if (theirs) "Mine" else "Theirs", maxLines = 1)
                    }
                    TextButton(onClick = onDrop, modifier = Modifier.heightIn(min = 48.dp)) { Text("Not a task", maxLines = 1) }
                }
            }
        }
        }
    }
}

/** A white rounded group of rows, the way the day's list is drawn. */
@Composable
private fun Grouped(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(Radius.card),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.edge),
    ) {
        Column { content() }
    }
}

/**
 * One of today's tasks (v1.41): its own white row, joined to its neighbours,
 * so it can be swiped, long-pressed to select, and ticked off.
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
) {
    val late = task.dueAt?.let { DateFormats.isOverdue(it) } == true
    val outer = Radius.card
    val inner = 6.dp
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
            .padding(bottom = 2.dp)
            .clip(shape)
            .combinedClickable(onClick = onOpen, onLongClick = onLongClick, onLongClickLabel = "Select"),
    ) {
        Row(
            Modifier
                .heightIn(min = 64.dp)
                .padding(start = Space.tight, end = Space.edge),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(enabled = !selectionMode, onClickLabel = "Mark done", role = Role.Checkbox, onClick = onDone),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(24.dp)
                        .border(2.dp, if (late) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline, CircleShape),
                )
            }
            Column(Modifier.weight(1f).padding(vertical = Space.snug)) {
                Text(task.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val meta = taskMeta(task)
                if (meta.isNotBlank()) {
                    Text(
                        meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (late) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (person != null && !selectionMode) {
                // Their badge opens their page: what else is open with them.
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .clickable(onClickLabel = "Open $person") { onOpenPerson(person) },
                    contentAlignment = Alignment.Center,
                ) {
                    PersonBadge(person, size = 28.dp)
                }
            }
        }
    }
}

@Composable
internal fun SuggestRow(
    task: TaskEntity,
    first: Boolean,
    last: Boolean,
    reason: String?,
    onOpen: () -> Unit,
    onAdd: () -> Unit,
) {
    // v1.42: joined rows, one per item, the way "Your day" is drawn.
    val outer = Radius.card
    val inner = 6.dp
    val shape = RoundedCornerShape(
        topStart = if (first) outer else inner,
        topEnd = if (first) outer else inner,
        bottomStart = if (last) outer else inner,
        bottomEnd = if (last) outer else inner,
    )
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.edge)
            .padding(bottom = 2.dp)
            .clip(shape)
            .clickable(onClick = onOpen),
    ) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .padding(start = Space.edge, end = Space.snug),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = Space.snug)) {
            Text(task.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val meta = reason ?: taskMeta(task)
            if (meta.isNotBlank()) {
                Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        FilledTonalButton(onClick = onAdd) { Text("Today") }
    }
    }
}

/** A promise owed to the user, in amber, with the nudge one tap away. */
@Composable
internal fun WaitingCard(task: TaskEntity, onOpen: () -> Unit, onNudge: () -> Unit, onOpenPerson: (String) -> Unit = {}) {
    val who = AlertCopy.from(task.sourceType, task.sourceLabel)
    val person = who?.takeIf { !it.contains(" in ") }
    Surface(
        onClick = onOpen,
        shape = RoundedCornerShape(Radius.card),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.edge, vertical = Space.tight),
    ) {
        Row(
            Modifier.padding(start = Space.step, end = Space.snug, top = Space.snug, bottom = Space.snug),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (who != null) {
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .clickable(enabled = person != null, onClickLabel = "Open $who") { person?.let(onOpenPerson) },
                    contentAlignment = Alignment.Center,
                ) {
                    PersonBadge(who, size = 36.dp)
                }
                Spacer(Modifier.width(Space.snug))
            }
            Column(Modifier.weight(1f)) {
                Text(task.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    taskMeta(task).ifBlank { "Promised to you" },
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(Space.snug))
            Button(
                onClick = onNudge,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.tertiary,
                    contentColor = MaterialTheme.colorScheme.onTertiary,
                ),
            ) { Text("Nudge") }
        }
    }
}

internal const val MAYBES_ON_TODAY = 3

/**
 * One maybe on Today: the whole title and the words it came from, never cut,
 * with Add and No. Read in seconds, decided in one tap.
 */
@Composable
internal fun MaybeCard(item: com.taskmind.data.db.entity.ReviewItemEntity, onAdd: () -> Unit, onNo: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        shape = RoundedCornerShape(Radius.card),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.edge, vertical = Space.tight),
    ) {
        Column(Modifier.padding(Space.edge), verticalArrangement = Arrangement.spacedBy(Space.tight)) {
            Text("Is this a task?", style = MaterialTheme.typography.labelMedium)
            Text(item.title, style = MaterialTheme.typography.titleMedium)
            item.sourceLabel?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.labelMedium)
            }
            item.evidence?.takeIf { it.isNotBlank() }?.let {
                Text("\u201C$it\u201D", style = MaterialTheme.typography.bodySmall, fontStyle = FontStyle.Italic)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Space.snug), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = onAdd) { Text("Add") }
                TextButton(onClick = onNo) { Text("Not a task") }
            }
        }
    }
}
