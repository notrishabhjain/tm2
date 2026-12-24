@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.taskmind.ui.today

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.taskmind.ui.design.Radius
import com.taskmind.ui.design.Space
import com.taskmind.ui.tasks.VoiceNoteButton

/**
 * One "New" button that opens into the three ways to add: type it, say it
 * (hold to record), or empty your head into a brain dump.
 */
@Composable
internal fun NewMenu(
    open: Boolean,
    onToggle: () -> Unit,
    onType: () -> Unit,
    onDump: () -> Unit,
    onMessage: (String) -> Unit,
) {
    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(Space.step)) {
        if (open) {
            MenuItem("Hold to speak") { VoiceNoteButton(onMessage = onMessage) }
            MenuItem("Brain dump") {
                SmallFloatingActionButton(onClick = onDump) { Icon(Icons.Outlined.EditNote, contentDescription = "Brain dump") }
            }
            MenuItem("Type a task") {
                SmallFloatingActionButton(onClick = onType) { Icon(Icons.Outlined.Edit, contentDescription = "Type a task") }
            }
        }
        ExtendedFloatingActionButton(
            onClick = onToggle,
            icon = { Icon(if (open) Icons.Filled.Close else Icons.Filled.Add, contentDescription = null) },
            text = { Text(if (open) "Close" else "New", fontWeight = FontWeight.Bold) },
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
}

@Composable
private fun MenuItem(label: String, button: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.step)) {
        Surface(
            shape = RoundedCornerShape(Radius.pill),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 2.dp,
        ) {
            Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = Space.step, vertical = Space.snug))
        }
        button()
    }
}
