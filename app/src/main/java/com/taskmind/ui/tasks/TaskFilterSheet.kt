package com.taskmind.ui.tasks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.InputChip
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.taskmind.profiles.Profile
import com.taskmind.ui.design.Space

/**
 * Everything that narrows or orders the list, in one place.
 *
 * Profile, sort, grouping and tags were a sort menu plus three rows of chips
 * permanently above the list - on a phone, a third of the screen before the
 * first task. They change rarely, so they live here; the list shows only what
 * is currently switched on (see [ActiveFilters]).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun FilterSheet(
    state: TaskListUiState,
    onDismiss: () -> Unit,
    onProfile: (Profile?) -> Unit,
    onSort: (SortMode) -> Unit,
    onGroup: (GroupMode) -> Unit,
    onTag: (String?) -> Unit,
    onArea: (String?) -> Unit = {},
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Space.edge)
                .padding(bottom = Space.section),
        ) {
            SheetLabel("Show")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.snug)) {
                FilterChip(selected = state.profile == null, onClick = { onProfile(null) }, label = { Text("Everything") })
                Profile.entries.forEach { profile ->
                    FilterChip(
                        selected = state.profile == profile,
                        onClick = { onProfile(if (state.profile == profile) null else profile) },
                        label = { Text(profile.label) },
                    )
                }
            }

            SheetLabel("Sort by")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.snug)) {
                SortMode.entries.forEach { mode ->
                    FilterChip(selected = state.sort == mode, onClick = { onSort(mode) }, label = { Text(mode.label) })
                }
            }

            if (state.areas.isNotEmpty()) {
                SheetLabel("Category")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.snug)) {
                    FilterChip(selected = state.area == null, onClick = { onArea(null) }, label = { Text("All categories") })
                    state.areas.forEach { area ->
                        FilterChip(
                            selected = state.area == area,
                            onClick = { onArea(if (state.area == area) null else area) },
                            label = { Text(area) },
                        )
                    }
                }
            }

            SheetLabel("Group")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.snug)) {
                GroupMode.entries.forEach { mode ->
                    FilterChip(selected = state.group == mode, onClick = { onGroup(mode) }, label = { Text(mode.label) })
                }
            }

            // Only tags the app worked out itself, and only ones that occur in
            // this view - a tag outlives its last task by not a second.
            if (state.tagCloud.isNotEmpty()) {
                SheetLabel("People, groups and topics")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(Space.snug),
                    verticalArrangement = Arrangement.spacedBy(Space.tight),
                ) {
                    state.tagCloud.forEach { tag ->
                        val isOn = state.tag?.equals(tag.value, ignoreCase = true) == true
                        FilterChip(
                            selected = isOn,
                            onClick = { onTag(if (isOn) null else tag.value) },
                            label = { Text(tag.value) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun SheetLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = Space.step, bottom = Space.tight),
    )
}

/** The filters currently narrowing the list, each removable in one tap. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ActiveFilters(
    profile: Profile?,
    tag: String?,
    onClearProfile: () -> Unit,
    onClearTag: () -> Unit,
    area: String? = null,
    onClearArea: () -> Unit = {},
) {
    if (profile == null && tag == null && area == null) return
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.step),
        horizontalArrangement = Arrangement.spacedBy(Space.snug),
    ) {
        profile?.let {
            InputChip(
                selected = true,
                onClick = onClearProfile,
                label = { Text(it.label) },
                trailingIcon = { Icon(Icons.Outlined.Close, contentDescription = "Show everything", modifier = Modifier.size(16.dp)) },
            )
        }
        tag?.let {
            InputChip(
                selected = true,
                onClick = onClearTag,
                label = { Text(it) },
                trailingIcon = { Icon(Icons.Outlined.Close, contentDescription = "Clear filter", modifier = Modifier.size(16.dp)) },
            )
        }
        area?.let {
            InputChip(
                selected = true,
                onClick = onClearArea,
                label = { Text(it) },
                trailingIcon = { Icon(Icons.Outlined.Close, contentDescription = "All categories", modifier = Modifier.size(16.dp)) },
            )
        }
    }
}
