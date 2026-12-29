package com.taskmind.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.taskmind.ui.components.SectionCard
import com.taskmind.ui.design.FilterChip
import com.taskmind.ui.design.Space
import com.taskmind.ui.theme.LocalRj
import com.taskmind.ui.theme.RjText
import com.taskmind.ui.theme.RjTheme
import com.taskmind.ui.theme.ThemePrefs
import com.taskmind.widget.TasksWidget

/** Colour, text size, spacing, light or dark. Every choice shows straight away. */
@Composable
fun AppearanceSection() {
    val context = LocalContext.current
    val dark = LocalRj.current.dark

    SectionCard(title = "Look", subtitle = "Changes show straight away, here and on the widget.") {
        Column(verticalArrangement = Arrangement.spacedBy(Space.edge)) {
            Choice("Colour", RjTheme.entries, ThemePrefs.theme(context), { it.label }, { theme ->
                Box(Modifier.size(20.dp).background((if (dark) theme.dark else theme.light).accent, CircleShape))
            }) {
                ThemePrefs.setTheme(context, it)
                TasksWidget.refresh(context)
            }
            Choice("Text size", RjText.entries, ThemePrefs.text(context), { it.label }) {
                ThemePrefs.setText(context, it)
                TasksWidget.refresh(context)
            }
            Choice("Spacing", listOf(false, true), ThemePrefs.roomy, { if (it) "Roomy" else "Compact" }) {
                ThemePrefs.setRoomy(context, it)
            }
            Choice(
                "Light or dark",
                listOf(null, false, true),
                ThemePrefs.darkOverride(context),
                { if (it == null) "Same as phone" else if (it) "Dark" else "Light" },
            ) { ThemePrefs.setDarkOverride(context, it) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Choice(
    title: String,
    options: List<T>,
    chosen: T,
    word: (T) -> String,
    mark: (@Composable (T) -> Unit)? = null,
    onPick: (T) -> Unit,
) {
    Column {
        Text(title, style = MaterialTheme.typography.labelMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.snug)) {
            options.forEach { option ->
                FilterChip(
                    selected = option == chosen,
                    onClick = { onPick(option) },
                    label = {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(Space.snug),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            mark?.invoke(option)
                            Text(word(option))
                        }
                    },
                )
            }
        }
    }
}
