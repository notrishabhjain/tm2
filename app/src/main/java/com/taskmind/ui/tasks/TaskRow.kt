package com.taskmind.ui.tasks

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import com.taskmind.ui.design.PersonBadge
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.taskmind.core.Priority
import com.taskmind.core.FollowUp
import com.taskmind.core.TaskStatus
import com.taskmind.data.db.entity.TaskEntity
import com.taskmind.ui.components.DateFormats
import com.taskmind.tagging.AutoTagger
import com.taskmind.ui.design.MetaChip
import com.taskmind.ui.design.Radius
import com.taskmind.ui.design.Space
import com.taskmind.ui.design.Touch

/**
 * One task.
 *
 * The old row gave the title, the date, the priority dot and the source equal
 * visual weight, so none of them stood out. Here the title is the only thing
 * at full contrast; everything else is support, and the single loud element -
 * the red edge on an overdue row - is reserved for the one state that needs
 * to interrupt someone scrolling past.
 */
@OptIn(ExperimentalComposeUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun TaskRow(
    task: TaskEntity,
    /** First and last in their section: those corners are fully round (v1.40). */
    first: Boolean = true,
    last: Boolean = true,
    /** Why the task is in Focus; null elsewhere. */
    reason: String? = null,
    selected: Boolean,
    selectionMode: Boolean,
    overdue: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleComplete: () -> Unit,
    /** v1.41: the person under the title opens their page. */
    onOpenPerson: (String) -> Unit = {},
) {
    val done = task.status == TaskStatus.COMPLETED
    // v1.40: rows sit on white, joined into one rounded block per section -
    // the outer corners round, the inner ones nearly square.
    val outer = Radius.card
    val inner = 6.dp
    val shape = RoundedCornerShape(
        topStart = if (first) outer else inner,
        topEnd = if (first) outer else inner,
        bottomStart = if (last) outer else inner,
        bottomEnd = if (last) outer else inner,
    )
    val container = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest

    Surface(
        color = container,
        shape = shape,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.edge)
            .clip(shape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Row(
            Modifier
                .heightIn(min = 64.dp)
                .padding(start = Space.tight, end = Space.edge, top = Space.tight, bottom = Space.tight),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The tick: a ring in the priority colour (red when late), filled
            // when done. 48dp to hit, 24dp to see.
            val ring = priorityColor(task.priority, overdue && !done)
            Box(
                Modifier
                    .size(Touch.min)
                    .clip(CircleShape)
                    .clickable(
                        onClickLabel = if (done) "Reopen" else "Mark done",
                        role = Role.Checkbox,
                        enabled = !selectionMode,
                        onClick = onToggleComplete,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (done) {
                    Box(
                        Modifier
                            .size(24.dp)
                            .background(MaterialTheme.colorScheme.primary, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                } else {
                    Box(
                        Modifier
                            .size(24.dp)
                            .border(2.dp, ring, CircleShape),
                    )
                }
            }

            Column(Modifier.weight(1f).padding(vertical = Space.snug)) {
                Text(
                    text = task.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    textDecoration = if (done) TextDecoration.LineThrough else null,
                    color = if (done) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (reason != null && !done) {
                    Text(
                        reason,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }

                // One line under the title: when, and who it is with - their
                // badge and name. The app, the source and the topic are on
                // the task's own screen.
                val who = remember(task.id, task.title, task.sourceLabel) {
                    TaskFilters.autoTags(task)
                        .firstOrNull { it.kind == AutoTagger.Kind.PERSON || it.kind == AutoTagger.Kind.GROUP }
                }
                val maybeDone = FollowUp.MAYBE_DONE_TAG in task.tags && !done
                if (task.dueAt != null || who != null || maybeDone) {
                    Spacer(Modifier.height(Space.hair))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Space.snug),
                    ) {
                        task.dueAt?.let { due ->
                            Text(
                                text = DateFormats.due(due),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (overdue && !done) FontWeight.Bold else FontWeight.Medium,
                                color = if (overdue && !done) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                        who?.let { tag ->
                            val isPerson = tag.kind == AutoTagger.Kind.PERSON
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(Radius.chip))
                                    .clickable(enabled = isPerson && !selectionMode, onClickLabel = "Open ${tag.value}") {
                                        onOpenPerson(tag.value)
                                    },
                            ) {
                                PersonBadge(tag.value, size = 18.dp)
                                Spacer(Modifier.width(Space.tight))
                                Text(
                                    tag.value.take(22),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                        if (maybeDone) {
                            MetaChip(text = "Maybe done?", color = MaterialTheme.colorScheme.secondary)
                        }
                    }
                }
            }
        }
    }
}

/** Overdue overrides priority: the deadline is the more urgent fact. */
@Composable
private fun priorityColor(priority: Priority, overdue: Boolean): Color = when {
    overdue -> MaterialTheme.colorScheme.error
    priority == Priority.HIGH -> MaterialTheme.colorScheme.error.copy(alpha = 0.65f)
    priority == Priority.MEDIUM -> MaterialTheme.colorScheme.primary
    else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
}
