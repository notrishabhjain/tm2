package com.taskmind.ui.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Help
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Schedule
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
 * The four tabs (v1.55), one question each.
 *
 * Tasks: what have I said yes to? Confirm: what needs my yes? Waiting: what do
 * others owe me? More: everything else - people, asking, searching, what was
 * skipped, and settings.
 */
enum class MainTab(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val icon: ImageVector,
) {
    TASKS("tasks", "Tasks", Icons.Filled.CheckCircle, Icons.Outlined.CheckCircle),
    CONFIRM("review", "Confirm", Icons.Filled.Help, Icons.Outlined.HelpOutline),
    WAITING("waiting", "Waiting", Icons.Filled.Schedule, Icons.Outlined.Schedule),
    MORE("more", "More", Icons.Filled.Menu, Icons.Outlined.Menu),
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
    /** How many questions are waiting, shown on Confirm. */
    confirmBadge: Int,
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
                            if (tab == MainTab.CONFIRM && confirmBadge > 0) {
                                BadgedBox(badge = { Badge { Text(confirmBadge.toString()) } }) {
                                    Icon(icon, contentDescription = tab.label)
                                }
                            } else {
                                Icon(icon, contentDescription = tab.label)
                            }
                        },
                        label = { Text(tab.label, fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold) },
                        alwaysShowLabel = true,
                        colors = NavigationBarItemDefaults.colors(
                            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            selectedTextColor = MaterialTheme.colorScheme.primary,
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
