package com.taskmind.ui.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight

/**
 * The four places worth keeping one tap away (v1.39).
 *
 * Today is where the day starts: what to decide, what to do, who to chase.
 * The Inbox is no longer a tab of its own - deciding on new tasks is the top
 * of Today, so nothing waits on a second screen. People gets its own tab,
 * because the app is about the people you deal with as much as the tasks.
 * Ask is the Twin. Tasks is the whole list, for when you go looking.
 *
 * Settings is behind your initials on Today: somewhere you go occasionally,
 * not a daily destination.
 */
enum class MainTab(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val icon: ImageVector,
) {
    TODAY("tasks", "Today", Icons.Filled.WbSunny, Icons.Outlined.WbSunny),
    PEOPLE("people", "People", Icons.Filled.People, Icons.Outlined.People),

    /** The twin: ask, plan, chase, undo. */
    ASK("twin", "Ask", Icons.Filled.AutoAwesome, Icons.Outlined.AutoAwesome),
    TASKS("list", "Tasks", Icons.Filled.Checklist, Icons.Outlined.Checklist),
}

/**
 * Wraps a top-level destination with the navigation bar.
 *
 * Only the tabs use this. A pushed screen - a task, a person, settings -
 * keeps a back arrow and no bar, so "deeper" always looks different from
 * "elsewhere".
 */
@Composable
fun MainShell(
    current: MainTab,
    /** New captured tasks waiting for a decision, shown on Today. */
    todayBadge: Int,
    onSelect: (MainTab) -> Unit,
    content: @Composable (Modifier) -> Unit,
) {
    Scaffold(
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                MainTab.entries.forEach { tab ->
                    val selected = tab == current
                    NavigationBarItem(
                        selected = selected,
                        onClick = { if (!selected) onSelect(tab) },
                        icon = {
                            val icon = if (selected) tab.selectedIcon else tab.icon
                            if (tab == MainTab.TODAY && todayBadge > 0) {
                                BadgedBox(badge = { Badge { Text(todayBadge.toString()) } }) {
                                    Icon(icon, contentDescription = tab.label)
                                }
                            } else {
                                Icon(icon, contentDescription = tab.label)
                            }
                        },
                        label = { Text(tab.label, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium) },
                        alwaysShowLabel = true,
                        colors = NavigationBarItemDefaults.colors(
                            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            selectedTextColor = MaterialTheme.colorScheme.onSurface,
                        ),
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(bottom = padding.calculateBottomPadding())) {
            content(Modifier)
        }
    }
}
