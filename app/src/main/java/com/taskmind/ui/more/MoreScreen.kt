package com.taskmind.ui.more

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.taskmind.ui.design.Grouped
import com.taskmind.ui.design.NavRow
import com.taskmind.ui.design.RowDivider
import com.taskmind.ui.design.Space

/** The More tab (v1.55): everything that is not a task list. */
@Composable
fun MoreScreen(
    onPeople: () -> Unit,
    onAsk: () -> Unit,
    onSearch: () -> Unit,
    onSkipped: () -> Unit,
    onSettings: () -> Unit,
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Text(
            "More",
            style = MaterialTheme.typography.displaySmall,
            modifier = Modifier.padding(start = Space.edge + Space.tight, end = Space.edge, top = Space.edge, bottom = Space.step),
        )
        Grouped {
            NavRow(title = "People", supporting = "What you owe each other", icon = Icons.Outlined.People, onClick = onPeople)
            RowDivider()
            NavRow(title = "Ask TaskMind", supporting = "Questions, plan my day", icon = Icons.Outlined.AutoAwesome, onClick = onAsk)
            RowDivider()
            NavRow(title = "Search all tasks", supporting = "Every task, with filters", icon = Icons.Outlined.Search, onClick = onSearch)
            RowDivider()
            NavRow(title = "Skipped and dropped", supporting = "Check if anything was missed", icon = Icons.Outlined.FilterList, onClick = onSkipped)
            RowDivider()
            NavRow(title = "Settings", supporting = "How TaskMind works for you", icon = Icons.Outlined.Settings, onClick = onSettings)
        }
    }
}
