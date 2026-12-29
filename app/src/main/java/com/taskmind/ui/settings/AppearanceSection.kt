package com.taskmind.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.taskmind.ui.components.SectionCard
import com.taskmind.ui.design.FilterChip
import com.taskmind.ui.design.Space
import com.taskmind.ui.theme.ThemePrefs

/** Light, dark, or whatever the phone is set to. A change shows straight away. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppearanceSection() {
    val context = LocalContext.current
    var dark by remember(context) { mutableStateOf(ThemePrefs.darkOverride(context)) }

    SectionCard(title = "Appearance") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.snug)) {
            val options = listOf<Pair<String, Boolean?>>(
                "Same as phone" to null,
                "Light" to false,
                "Dark" to true,
            )
            options.forEach { (label, value) ->
                FilterChip(
                    selected = dark == value,
                    onClick = {
                        dark = value
                        ThemePrefs.setDarkOverride(context, value)
                    },
                    label = { Text(label) },
                )
            }
        }
    }
}
