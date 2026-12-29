@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.taskmind.ui.today

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.taskmind.core.CapturePulse
import com.taskmind.core.DateResolver
import com.taskmind.ui.design.Button
import com.taskmind.ui.design.Radius
import com.taskmind.ui.design.Space
import com.taskmind.ui.design.TextButton
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

private val dayFormat = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH)

@Composable
internal fun Header(initials: String, onOpenSettings: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = Space.edge + Space.tight, end = Space.edge, top = Space.edge),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                Instant.ofEpochMilli(System.currentTimeMillis()).atZone(DateResolver.IST).format(dayFormat),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text("Today", style = MaterialTheme.typography.displaySmall)
        }
        Surface(
            onClick = onOpenSettings,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.size(48.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (initials.isBlank()) {
                    Icon(Icons.Outlined.Settings, contentDescription = "Settings")
                } else {
                    Text(initials, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

/** Capture is working: said quietly, in one line. */
@Composable
internal fun Listening(onClick: () -> Unit) {
    // v1.41: tappable - it opens what was read and is not on the list.
    Row(
        Modifier
            .padding(start = Space.edge, top = Space.snug)
            .clip(RoundedCornerShape(Radius.pill))
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .clickable(onClickLabel = "See what is not yet a task", onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = Space.step, vertical = Space.tight),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary),
        )
        Spacer(Modifier.width(Space.snug))
        Text(
            "Listening to your chats, calls and email",
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.weight(1f, fill = false),
            color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
        Icon(
            androidx.compose.material.icons.Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.size(20.dp),
        )
    }
}

/**
 * Capture has stopped: what, and the one button that fixes it. The whole
 * card opens "Not yet tasks" (v1.41), which lists the messages affected.
 */
@Composable
internal fun PulseCard(problem: CapturePulse.Problem, onOpen: () -> Unit, onAction: () -> Unit) {
    Surface(
        onClick = onOpen,
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = RoundedCornerShape(Radius.card),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.edge, vertical = Space.snug),
    ) {
        Column(Modifier.padding(Space.edge), verticalArrangement = Arrangement.spacedBy(Space.snug)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(problem.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Icon(
                    androidx.compose.material.icons.Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = "See the messages",
                )
            }
            Text(problem.body, style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(Space.snug), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = onAction,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) { Text(problem.actionLabel) }
                TextButton(
                    onClick = onOpen,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onErrorContainer),
                ) { Text("See the messages") }
            }
        }
    }
}

/** One quiet line that opens a list. */
@Composable
internal fun LinkLine(text: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.padding(horizontal = Space.snug, vertical = Space.tight)) {
        Text(text)
        Icon(
            androidx.compose.material.icons.Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
        )
    }
}

/** A card that opens a screen: a title, a line, a chevron. */
@Composable
internal fun LinkCard(title: String, body: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(Radius.card),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.edge, vertical = Space.section),
    ) {
        Row(Modifier.padding(horizontal = Space.edge, vertical = Space.step), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.hair)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(
                androidx.compose.material.icons.Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.outline,
            )
        }
    }
}

@Composable
internal fun Nudge(title: String, body: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shape = RoundedCornerShape(Radius.card),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.edge, vertical = Space.snug),
    ) {
        Column(Modifier.padding(Space.edge), verticalArrangement = Arrangement.spacedBy(Space.hair)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(body, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
