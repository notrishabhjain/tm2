package com.taskmind.ui.tasks

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import com.taskmind.core.SmartReminder
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.taskmind.core.ChatContext
import com.taskmind.data.db.entity.ProjectEntity
import com.taskmind.ui.design.Space
import com.taskmind.ui.design.Touch

/** The task's date, time and reminder, edited in a sheet over the task. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WhenSheet(
    dueAt: Long?,
    reminderAt: Long?,
    onDismiss: () -> Unit,
    onSave: (Long?, Long?) -> Unit,
) {
    val now = System.currentTimeMillis()
    var due by remember { mutableStateOf(dueAt) }
    var choice by remember { mutableStateOf(SmartReminder.describe(reminderAt, dueAt, now)) }
    // An existing reminder that no choice describes - set by a snooze, say -
    // is kept as it is unless the person touches the reminder row.
    var touched by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Space.edge)
                .padding(bottom = Space.section),
        ) {
            Text("When", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(Space.step))
            WhenFields(
                dueAt = due,
                onDueAt = {
                    due = it
                    touched = true
                },
                reminder = choice,
                onReminder = {
                    choice = it
                    touched = true
                },
            )
            Spacer(Modifier.height(Space.step))
            Row(horizontalArrangement = Arrangement.spacedBy(Space.snug)) {
                TextButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("Cancel") }
                Button(
                    onClick = {
                        val reminder = if (touched) {
                            SmartReminder.resolve(choice, due, System.currentTimeMillis())
                        } else {
                            reminderAt
                        }
                        onSave(due, reminder)
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("Save") }
            }
        }
    }
}

/**
 * Which matter the task belongs to: an existing one, a new one, or none.
 * The model files most captured tasks itself; this is for when it guessed
 * wrong, or for a task typed by hand.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun MatterSheet(
    matters: List<ProjectEntity>,
    currentId: String?,
    onDismiss: () -> Unit,
    onPick: (String?) -> Unit,
    onCreate: (String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Space.edge)
                .padding(bottom = Space.section),
        ) {
            Text("Matter", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(
                "An ongoing piece of work - a project, a deal, a hire. Tasks under one are listed together.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(Space.step))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.snug)) {
                FilterChip(selected = currentId == null, onClick = { onPick(null) }, label = { Text("None") })
                matters.forEach { m ->
                    FilterChip(selected = currentId == m.id, onClick = { onPick(m.id) }, label = { Text(m.name) })
                }
            }
            Spacer(Modifier.height(Space.step))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.snug),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(MAX_MATTER_NAME) },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("New matter") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium,
                )
                TextButton(onClick = { onCreate(name) }, enabled = name.isNotBlank()) { Text("Add") }
            }
        }
    }
}

private const val MAX_MATTER_NAME = ChatContext.MAX_MATTER_NAME

internal const val HOUR = 60 * 60 * 1000L

/**
 * One label/value line, at the height of the text and no more.
 *
 * The fixed label column is what makes a stack of these scannable: the values
 * line up, so the eye runs down one column instead of reading every row.
 */
@Composable
internal fun Fact(label: String, value: String, valueColor: Color? = null) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = Space.tight),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(104.dp),
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = valueColor ?: MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** One other task, tappable, with just enough to recognise it by. */
@Composable
internal fun RelatedRow(
    title: String,
    meta: String,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Touch.min)
            .clickable(onClick = onClick)
            .padding(vertical = Space.tight),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(Space.snug))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                meta,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** A small heading, with an optional right-aligned summary of the group. */
@Composable
internal fun Label(text: String, trailing: String? = null) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(bottom = Space.snug),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // v1.40: sentence case and bold, like every section heading now.
        Text(
            text,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (trailing != null) {
            Spacer(Modifier.weight(1f))
            Text(
                trailing,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * The space between one group and the next (v1.40). Groups are told apart by
 * their white cards and bold headings now, so a hairline is no longer needed.
 */
@Composable
internal fun Rule() {
    Spacer(Modifier.height(Space.section))
}
