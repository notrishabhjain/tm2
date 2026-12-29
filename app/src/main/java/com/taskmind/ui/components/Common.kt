package com.taskmind.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.PriorityHigh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.taskmind.core.DateResolver
import com.taskmind.core.SmartReminder
import com.taskmind.ui.design.Space
import com.taskmind.ui.theme.LocalRj
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Spec 16: every view has an empty state. A list with no empty state ships as a
 * blank rectangle, and the user concludes the app is broken.
 */
@Composable
fun EmptyState(
    title: String,
    body: String,
    icon: ImageVector = Icons.Outlined.Inbox,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(Space.breath),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // v1.40: the icon sits in a soft tonal circle, as on every new screen.
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.size(72.dp),
        ) {
            androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
                Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(32.dp))
            }
        }
        Spacer(Modifier.height(Space.edge))
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(Space.snug))
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (action != null) {
            Spacer(Modifier.height(Space.card))
            action()
        }
    }
}

@Composable
fun SectionCard(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    // v1.40: a white card with soft round corners on the plain ground, the
    // same surface every redesigned screen uses for a group of things.
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = Space.edge, vertical = Space.snug),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(com.taskmind.ui.design.Radius.card),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Column(Modifier.padding(Space.card)) {
            Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            if (subtitle != null) {
                Spacer(Modifier.height(Space.tight))
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(Space.step))
            content()
        }
    }
}

@Composable
fun LabeledSwitch(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    description: String? = null,
    enabled: Boolean = true,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = Space.snug),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (description != null) {
                Text(
                    description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.width(Space.step))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            modifier = Modifier.semantics { contentDescription = label },
        )
    }
}

@Composable
fun SliderRow(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    format: (Float) -> String = { String.format(Locale.US, "%.2f", it) },
    description: String? = null,
) {
    Column(Modifier.padding(vertical = Space.snug)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(format(value), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        }
        if (description != null) {
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            steps = steps,
            modifier = Modifier.semantics { contentDescription = label },
        )
    }
}

/** A state: a mark and a word, so it reads without the colour. */
@Composable
fun StatusPill(text: String, ok: Boolean, modifier: Modifier = Modifier) {
    val rj = LocalRj.current
    val ink = if (ok) rj.ok else rj.bad
    Row(
        modifier
            .clip(CircleShape)
            .background(if (ok) rj.okSoft else rj.badSoft)
            .padding(start = Space.snug, end = Space.step, top = Space.tight, bottom = Space.tight),
        horizontalArrangement = Arrangement.spacedBy(Space.tight),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (ok) Icons.Outlined.Check else Icons.Outlined.PriorityHigh,
            contentDescription = null,
            tint = ink,
            modifier = Modifier.size(16.dp),
        )
        Text(text = text, style = MaterialTheme.typography.labelMedium, color = ink)
    }
}

@Composable
fun KeyValueRow(key: String, value: String, valueColor: Color = MaterialTheme.colorScheme.onSurface) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = Space.tight),
        horizontalArrangement = Arrangement.spacedBy(Space.edge),
    ) {
        Text(
            key,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = valueColor,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1.4f, fill = false),
        )
    }
}

/**
 * Dates are always shown in IST, matching how they were resolved (spec 14.1).
 * Showing a device-local time for a deadline that was reasoned about in IST is
 * how an off-by-one-day bug becomes invisible.
 */
object DateFormats {

    /** A code-side name as a word: "PENDING_EXTRACTION" is "Pending extraction". */
    fun word(name: String): String = name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }

    private val dayMonth = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
    private val dayMonthYear = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
    private val timeOnly = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)
    private val full = DateTimeFormatter.ofPattern("EEE d MMM yyyy, HH:mm", Locale.ENGLISH)
    private val weekdayDayMonth = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)

    fun due(millis: Long?, now: Long = System.currentTimeMillis()): String {
        if (millis == null) return "No date"
        val zoned = Instant.ofEpochMilli(millis).atZone(DateResolver.IST)
        val today = Instant.ofEpochMilli(now).atZone(DateResolver.IST).toLocalDate()
        val date = zoned.toLocalDate()
        // A task due on a day rather than at a time is stored at the 18:00
        // default; printing "18:00" on it claims a precision nobody gave.
        val time = if (SmartReminder.isDateOnly(millis)) "" else " " + zoned.format(timeOnly)
        return when {
            date == today -> "Today$time"
            date == today.plusDays(1) -> "Tomorrow$time"
            date == today.minusDays(1) -> "Yesterday$time"
            date.year == today.year -> "${zoned.format(dayMonth)}$time"
            else -> "${zoned.format(dayMonthYear)}$time"
        }
    }

    /** "Fri 24 Oct, 16:00", or "Fri 24 Oct" for a task due on a day. */
    fun dueLong(millis: Long): String {
        val zoned = Instant.ofEpochMilli(millis).atZone(DateResolver.IST)
        val day = zoned.format(weekdayDayMonth)
        return if (SmartReminder.isDateOnly(millis)) day else "$day, ${zoned.format(timeOnly)}"
    }

    fun full(millis: Long): String =
        Instant.ofEpochMilli(millis).atZone(DateResolver.IST).format(full)

    fun timestamp(millis: Long): String =
        Instant.ofEpochMilli(millis).atZone(DateResolver.IST).format(full)

    fun isOverdue(millis: Long?, now: Long = System.currentTimeMillis()): Boolean =
        millis != null && millis < now
}

