package com.taskmind.ui.tasks

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import com.taskmind.core.Areas
import com.taskmind.core.Priority
import com.taskmind.core.QuickAdd
import com.taskmind.core.Recurrence
import com.taskmind.core.SmartReminder
import com.taskmind.ui.components.DateFormats
import com.taskmind.ui.design.Button
import com.taskmind.ui.design.FilterChip
import com.taskmind.ui.design.OutlinedTextField
import com.taskmind.ui.design.Space
import com.taskmind.ui.design.TextButton
import com.taskmind.ui.theme.PriorityStyle

/**
 * Manual task entry (spec 16). Everything created here goes through the intake
 * funnel, exactly like a captured commitment.
 *
 * Also the "Save to TaskMind" sheet for something shared in (v1.47): it opens
 * from a [prefill], takes a better reading when one arrives (only into fields
 * the person has not touched), and every task can be filed under a category.
 */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun TaskEditorSheet(
    onDismiss: () -> Unit,
    onSave: (
        title: String,
        notes: String?,
        dueAt: Long?,
        priority: Priority,
        tags: List<String>,
        reminderAt: Long?,
        recurrenceRule: String?,
        area: String?,
    ) -> Unit,
    initialTitle: String = "",
    prefill: EditorPrefill? = null,
    /** The person's categories, to file the task under. */
    areas: List<String> = emptyList(),
    /** Adds a category they typed; null hides "+ New". */
    onNewArea: ((String) -> Unit)? = null,
    heading: String = "New task",
    /** One line under the heading: what is happening, or what to check. */
    status: String? = null,
    /** Something is still being read: a bar shows under the heading. */
    reading: Boolean = false,
    /** Below the fields, above the buttons: a way out to another flow. */
    footer: (@Composable () -> Unit)? = null,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var title by remember { mutableStateOf(prefill?.title ?: initialTitle) }
    var notes by remember { mutableStateOf(prefill?.notes.orEmpty()) }
    var tagsText by remember { mutableStateOf(prefill?.tags?.joinToString(", ").orEmpty()) }
    var priority by remember { mutableStateOf(prefill?.priority ?: Priority.MEDIUM) }
    var dueAt by remember { mutableStateOf(prefill?.dueAt) }
    var area by remember { mutableStateOf(prefill?.area) }
    // Set by the first change the person makes: from then on a better reading
    // arriving late never overwrites their work.
    var edited by remember { mutableStateOf(false) }
    LaunchedEffect(prefill?.version) {
        val p = prefill ?: return@LaunchedEffect
        if (!edited) {
            title = p.title
            notes = p.notes
            tagsText = p.tags.joinToString(", ")
            priority = p.priority
            dueAt = p.dueAt
            area = p.area
        }
    }
    var reminder by remember { mutableStateOf(SmartReminder.Choice.SMART) }
    var recurrence by remember { mutableStateOf<String?>(null) }
    // Dates typed into the title ("call Rahul tomorrow 5pm") are read as the
    // due date unless a date has been picked by hand or the reading refused.
    // A prefilled title is somebody's words ("Read: Friday night deploys"):
    // not read for dates unless the person edits it.
    var ignoreTyped by remember { mutableStateOf(prefill != null) }
    val typed = remember(title) { QuickAdd.parse(title, System.currentTimeMillis()) }
    val useTyped = !ignoreTyped && dueAt == null && typed.dueAt != null

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Space.card)
                .padding(bottom = Space.breath),
        ) {
            Text(heading, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            if (reading) {
                Spacer(Modifier.height(Space.snug))
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            if (status != null) {
                Spacer(Modifier.height(Space.snug))
                Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.height(Space.edge))

            OutlinedTextField(
                value = title,
                onValueChange = {
                    title = it
                    edited = true
                    ignoreTyped = false
                },
                label = { Text("What needs doing?") },
                placeholder = { Text("e.g. Call Rahul tomorrow 5pm") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = false,
            )
            if (useTyped) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Due ${DateFormats.dueLong(typed.dueAt!!)} - read from \"${typed.matched}\"",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { ignoreTyped = true }) { Text("Keep as text") }
                }
            }
            Spacer(Modifier.height(Space.step))

            OutlinedTextField(
                value = notes,
                onValueChange = {
                    notes = it
                    edited = true
                },
                label = { Text("Notes (optional)") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
            )
            Spacer(Modifier.height(Space.edge))

            if (areas.isNotEmpty() || onNewArea != null) {
                Text("Category", style = MaterialTheme.typography.labelLarge)
                var adding by remember { mutableStateOf(false) }
                var newName by remember { mutableStateOf("") }
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(Space.snug),
                ) {
                    areas.forEach { name ->
                        FilterChip(
                            selected = area.equals(name, ignoreCase = true),
                            onClick = {
                                area = if (area.equals(name, ignoreCase = true)) null else name
                                edited = true
                            },
                            label = { Text(name) },
                        )
                    }
                    if (onNewArea != null && areas.size < Areas.MAX) {
                        FilterChip(
                            selected = adding,
                            onClick = { adding = !adding },
                            label = { Text("+ New") },
                        )
                    }
                }
                if (adding && onNewArea != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = newName,
                            onValueChange = { newName = it.take(Areas.MAX_NAME) },
                            label = { Text("New category") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            enabled = Areas.clean(newName) != null,
                            onClick = {
                                val spelled = Areas.with(areas, newName).second
                                if (spelled != null) {
                                    onNewArea(spelled)
                                    area = spelled
                                    edited = true
                                }
                                newName = ""
                                adding = false
                            },
                        ) { Text("Add") }
                    }
                }
                Spacer(Modifier.height(Space.edge))
            }

            Text("Priority", style = MaterialTheme.typography.labelLarge)
            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Space.snug),
                verticalArrangement = Arrangement.spacedBy(Space.snug),
            ) {
                Priority.entries.forEach { option ->
                    FilterChip(
                        selected = priority == option,
                        onClick = {
                            priority = option
                            edited = true
                        },
                        label = { Text(PriorityStyle.label(option)) },
                    )
                }
            }
            Spacer(Modifier.height(Space.edge))

            WhenFields(
                dueAt = dueAt,
                onDueAt = {
                    dueAt = it
                    edited = true
                },
                reminder = reminder,
                onReminder = { reminder = it },
            )
            Spacer(Modifier.height(Space.edge))

            Text("Repeats", style = MaterialTheme.typography.labelLarge)
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(Space.snug),
            ) {
                listOf(null, "DAILY", "WEEKLY", "MONTHLY", "CUSTOM:14d").forEach { rule ->
                    FilterChip(
                        selected = recurrence == rule,
                        onClick = { recurrence = rule },
                        label = { Text(rule?.let { Recurrence.describe(it) ?: it } ?: "Never") },
                    )
                }
            }
            Spacer(Modifier.height(Space.edge))

            OutlinedTextField(
                value = tagsText,
                onValueChange = {
                    tagsText = it
                    edited = true
                },
                label = { Text("Tags, comma separated") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            Spacer(Modifier.height(Space.card))

            if (footer != null) {
                footer()
                Spacer(Modifier.height(Space.snug))
            }

            Row(horizontalArrangement = Arrangement.spacedBy(Space.step)) {
                TextButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("Cancel") }
                Button(
                    onClick = {
                        val finalTitle = if (useTyped) typed.title.ifBlank { title.trim() } else title.trim()
                        val finalDue = if (useTyped) typed.dueAt else dueAt
                        onSave(
                            finalTitle,
                            notes.trim().ifBlank { null },
                            finalDue,
                            priority,
                            tagsText.split(',').map { it.trim() }.filter { it.isNotEmpty() },
                            SmartReminder.resolve(reminder, finalDue, System.currentTimeMillis()),
                            recurrence,
                            area,
                        )
                    },
                    enabled = title.isNotBlank(),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Add task")
                }
            }
        }
    }
}
