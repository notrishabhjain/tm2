package com.taskmind.ui.design

import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.taskmind.core.Initials
import com.taskmind.core.RelativeTime
import com.taskmind.core.SourceType
import com.taskmind.data.db.entity.TaskEntity
import com.taskmind.intake.AlertCopy
import com.taskmind.ui.components.DateFormats
import com.taskmind.ui.design.TextButton
import com.taskmind.ui.theme.LocalRj
import com.taskmind.ui.theme.RjHue

/**
 * The pieces the v1.39 screens share: a face for every person, section
 * headings with one action, small coloured labels, and the one-line summary
 * of where a task came from.
 */

/** A person's colours, the same on every screen and in the web app. */
@Composable
fun personColors(name: String): Pair<Color, Color> {
    val hue = RjHue.entries[Initials.tone(name, RjHue.entries.size)]
    return if (LocalRj.current.dark) hue.softDark to hue.textDark else hue.soft to hue.text
}

/** A round badge with a person's initials. */
@Composable
fun PersonBadge(name: String, size: Dp = 32.dp, modifier: Modifier = Modifier) {
    val (bg, ink) = personColors(name)
    // Sized in dp, not sp: the full name is always beside it.
    val letters = with(LocalDensity.current) { maxOf(13f, size.value * 0.38f).dp.toSp() }
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(bg),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            Initials.of(name),
            color = ink,
            fontWeight = FontWeight.Bold,
            fontSize = letters,
            maxLines = 1,
        )
    }
}

/** A person's colour alone, for a line that already says the name. */
@Composable
fun PersonDot(name: String, modifier: Modifier = Modifier) {
    Box(modifier.size(8.dp).clip(CircleShape).background(personColors(name).second))
}

/** A section's heading: bold title, a quiet count or note, and at most one action. */
@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    note: String? = null,
    action: String? = null,
    onAction: () -> Unit = {},
    /** v1.41: tapping the heading itself opens the full list behind it. */
    onTitle: (() -> Unit)? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(start = Space.edge, end = Space.snug, top = Space.section, bottom = Space.snug),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.snug),
    ) {
        Row(
            Modifier
                .weight(1f)
                .heightIn(min = if (onTitle != null) 48.dp else 32.dp)
                .clip(RoundedCornerShape(Radius.chip))
                .clickable(enabled = onTitle != null, onClickLabel = "Open $title") { onTitle?.invoke() }
                .padding(horizontal = Space.tight, vertical = Space.hair),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.snug),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f, fill = false))
            note?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (onTitle != null) {
                androidx.compose.material3.Icon(
                    androidx.compose.material.icons.Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        if (action != null) {
            TextButton(onClick = onAction) { Text(action) }
        }
    }
}

/** A small rounded label: a due date, a status. */
@Composable
fun Pill(text: String, container: Color, content: Color, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = content,
        maxLines = 1,
        modifier = modifier
            .clip(CircleShape)
            .background(container)
            .padding(horizontal = Space.step, vertical = Space.tight),
    )
}

/**
 * The second line of a task: when it is due, then who and where it came
 * from. "Today 17:00 · Priya on WhatsApp", "Overdue · from a call with Rahul".
 */
fun taskMeta(task: TaskEntity, now: Long = System.currentTimeMillis()): String {
    val parts = mutableListOf<String>()
    task.dueAt?.let { due ->
        parts += if (DateFormats.isOverdue(due, now) && !com.taskmind.core.SmartReminder.isDateOnly(due)) {
            "Overdue · " + DateFormats.due(due, now)
        } else {
            DateFormats.due(due, now)
        }
    }
    val who = AlertCopy.from(task.sourceType, task.sourceLabel)
    val where = AlertCopy.source(task.sourceType, task.sourceApp)
    when {
        task.sourceType == SourceType.CALL && who != null -> parts += "call with $who"
        who != null && where != null -> parts += "$who on $where"
        who != null -> parts += who
        where != null -> parts += where
        task.sourceType == SourceType.MANUAL -> {}
    }
    return parts.joinToString(" · ").replaceFirstChar { it.uppercase() }
}

/** "Priya Sharma · WhatsApp · 2 min": the line above a captured task's card. */
fun captureLine(task: TaskEntity, now: Long = System.currentTimeMillis()): String =
    listOfNotNull(
        AlertCopy.source(task.sourceType, task.sourceApp),
        RelativeTime.ago(task.createdAt, now),
    ).joinToString(" · ")
