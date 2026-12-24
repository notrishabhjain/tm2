package com.taskmind.ui.tasks

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Today
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.taskmind.core.WeeklyReview
import com.taskmind.core.Standing
import com.taskmind.data.db.entity.TaskEntity
import com.taskmind.ui.components.DateFormats
import com.taskmind.ui.design.CountPill
import com.taskmind.ui.design.Radius
import com.taskmind.ui.design.Space
import com.taskmind.ui.design.Touch

/** A suggestion for today: the task, why it is suggested, and one tap to add it. */
@Composable
internal fun SuggestRow(task: TaskEntity, reason: String?, onAdd: () -> Unit, onOpen: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .heightIn(min = Touch.min)
            .padding(start = Space.edge, end = Space.snug, top = Space.tight, bottom = Space.tight),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(task.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val meta = listOfNotNull(reason, task.dueAt?.let { DateFormats.due(it) }, task.area)
            if (meta.isNotEmpty()) {
                Text(
                    meta.joinToString("  \u00b7  "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        TextButton(onClick = onAdd) { Text("+ Today") }
    }
}

/** One person in the People view: what you owe them, what they owe you. */
@Composable
internal fun PersonRow(person: Standing.Person, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(Radius.row),
        color = Color.Transparent,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.snug)
            .clickable(onClick = onClick),
    ) {
        Column(
            Modifier
                .heightIn(min = Touch.min)
                .padding(horizontal = Space.step, vertical = Space.snug),
        ) {
            Text(person.name, style = MaterialTheme.typography.bodyLarge)
            val owed = listOfNotNull(
                person.youOwe.takeIf { it > 0 }?.let { "You owe $it" },
                person.theyOwe.takeIf { it > 0 }?.let { "they owe you $it" },
            ).joinToString(", ").replaceFirstChar { it.uppercase() }
            Text(
                listOfNotNull(owed, person.next).joinToString(" - "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun SectionHeading(
    label: String,
    count: Int,
    urgent: Boolean,
    action: String? = null,
    onAction: () -> Unit = {},
) {
    val color = if (urgent) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = Space.edge + Space.tight, end = Space.edge, top = Space.edge, bottom = Space.snug),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // v1.40: a bold heading with its count, like the other tabs' sections.
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = if (urgent) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.width(Space.snug))
        CountPill(count, color)
        if (action != null) {
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onAction) { Text(action) }
        }
    }
}

/**
 * A bundle's heading, with the one action the whole feature exists for.
 *
 * The reason line is not decoration. The app decided these belong together,
 * and a grouping that cannot say why is one nobody will trust enough to hit
 * "Complete all" on.
 */
@Composable
internal fun BundleHeading(group: TaskBundles.Group, onCompleteAll: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = Space.edge, end = Space.snug, top = Space.step, bottom = Space.tight),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Outlined.Link,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(Space.snug))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = group.bundle.label,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.width(Space.snug))
                CountPill(group.tasks.size, MaterialTheme.colorScheme.primary)
            }
            Text(
                text = group.bundle.reason,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        TextButton(onClick = onCompleteAll) { Text("Complete all") }
    }
}

/** What is stopping capture, in the error colours, with the one button that fixes it (v1.37.1). */
@Composable
internal fun PulseBanner(problem: com.taskmind.core.CapturePulse.Problem, onAction: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(Radius.card),
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.edge, vertical = Space.snug),
    ) {
        Column(Modifier.padding(Space.edge)) {
            Text(
                problem.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            Text(
                problem.body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            TextButton(onClick = onAction) { Text(problem.actionLabel) }
        }
    }
}

/**
 * Asks for the user's name until it has one.
 *
 * The only banner on this screen: everything about group chats depends on it,
 * and it was previously a card on a Status screen nothing in the app linked to.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NameBanner(title: String, body: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(Radius.card),
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.edge, vertical = Space.snug),
    ) {
        Row(
            Modifier.padding(Space.edge),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Outlined.Person,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Spacer(Modifier.width(Space.step))
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Text(
                    body,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f),
                )
            }
        }
    }
}

/** The last seven days, at the top of the Done view. */
@Composable
internal fun WeekCard(week: WeeklyReview.Summary) {
    Surface(
        shape = RoundedCornerShape(Radius.card),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.edge, vertical = Space.snug),
    ) {
        Column(Modifier.padding(Space.edge)) {
            Text("This week", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(week.headline, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
            week.lines().forEach { line ->
                Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SelectionBar(
    count: Int,
    onClear: () -> Unit,
    onComplete: () -> Unit,
    onDelete: () -> Unit,
    /** v1.41: select everything the screen shows; hidden once all are. */
    onSelectAll: (() -> Unit)? = null,
    /** Put the selection on today's list. */
    onToday: (() -> Unit)? = null,
    /** v1.47: file the selection under a category. */
    onCategory: (() -> Unit)? = null,
) {
    TopAppBar(
        title = { Text("$count selected") },
        navigationIcon = {
            IconButton(onClick = onClear) {
                Icon(Icons.Outlined.Close, contentDescription = "Clear selection")
            }
        },
        actions = {
            if (onSelectAll != null) {
                IconButton(onClick = onSelectAll) {
                    Icon(Icons.Outlined.SelectAll, contentDescription = "Select all")
                }
            }
            if (onToday != null) {
                IconButton(onClick = onToday) {
                    Icon(Icons.Outlined.Today, contentDescription = "Put on today's list")
                }
            }
            if (onCategory != null) {
                IconButton(onClick = onCategory) {
                    Icon(Icons.Outlined.Category, contentDescription = "Set category")
                }
            }
            IconButton(onClick = onComplete) {
                Icon(Icons.Outlined.DoneAll, contentDescription = "Complete selected")
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Outlined.Delete, contentDescription = "Delete selected")
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
        ),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SearchField(query: String, onQuery: (String) -> Unit, onClose: () -> Unit) {
    // The field keeps its own text. The list is worked out off the main
    // thread, and a field fed back from that would lose letters typed faster
    // than the list can catch up.
    var text by rememberSaveable { mutableStateOf(query) }
    TextField(
        value = text,
        onValueChange = {
            text = it
            onQuery(it)
        },
        placeholder = { Text("Search, or ask a question") },
        singleLine = true,
        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
        trailingIcon = {
            IconButton(onClick = onClose) {
                Icon(Icons.Outlined.Close, contentDescription = "Close search")
            }
        },
        colors = TextFieldDefaults.colors(
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
        shape = RoundedCornerShape(Radius.card),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.edge, vertical = Space.snug),
    )
}

/** "All" and one chip per category (v1.47), under the view chips; a tap again clears it. */
@Composable
internal fun CategoryChips(areas: List<String>, selected: String?, onSelect: (String?) -> Unit) {
    if (areas.isEmpty()) return
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = Space.step),
        horizontalArrangement = Arrangement.spacedBy(Space.snug),
    ) {
        FilterChip(selected = selected == null, onClick = { onSelect(null) }, label = { Text("All") })
        areas.forEach { name ->
            val on = selected.equals(name, ignoreCase = true)
            FilterChip(
                selected = on,
                onClick = { onSelect(if (on) null else name) },
                label = { Text(name) },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ViewChips(state: TaskListUiState, views: List<TaskView>, onSelect: (TaskView) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = Space.step, vertical = Space.tight),
        horizontalArrangement = Arrangement.spacedBy(Space.snug),
    ) {
        views.forEach { view ->
            val count = state.counts[view] ?: 0
            FilterChip(
                selected = state.view == view,
                onClick = { onSelect(view) },
                label = { Text(if (count > 0) "${view.label}  $count" else view.label) },
            )
        }
    }
}

/** Three words or more, or a question mark: worth offering to ask. */
internal fun looksLikeQuestion(query: String): Boolean {
    val q = query.trim()
    return q.endsWith("?") || q.split(Regex("\\s+")).size >= 3
}
