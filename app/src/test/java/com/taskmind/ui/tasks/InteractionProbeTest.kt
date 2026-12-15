package com.taskmind.ui.tasks

import android.app.Application
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.taskmind.data.db.entity.TaskEntity
import com.taskmind.prefs.UiPreferences.SwipeAction
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * TEMPORARY (v1.42): where do the tick and long press go? Prints, never
 * fails. Removed before release.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class InteractionProbeTest {

    @get:Rule
    val rule = createComposeRule()

    private val now = System.currentTimeMillis()
    private val task = TaskEntity(id = "a", title = "Task a", titleKey = "task a", createdAt = now, updatedAt = now)
    private val log = mutableListOf<String>()

    @Composable
    private fun Real() = TaskRow(
        task = task, selected = false, selectionMode = false, overdue = false,
        onClick = { log += "open" }, onLongClick = { log += "long" }, onToggleComplete = { log += "tick" },
    )

    private val checkbox = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox)

    private fun run(case: String, content: @Composable () -> Unit) {
        rule.setContent { MaterialTheme { content() } }
        rule.waitForIdle()
        val r = mutableListOf<String>()
        fun step(name: String, block: () -> Unit) {
            log.clear()
            val error = runCatching(block).exceptionOrNull()
            rule.waitForIdle()
            r += "$name=" + (error?.let { "ERR(${it.javaClass.simpleName}: ${it.message?.take(80)})" } ?: log.toString())
        }
        step("tickTouch") { rule.onNode(checkbox).performClick() }
        step("tickSemantic") { rule.onNode(checkbox).performSemanticsAction(SemanticsActions.OnClick) }
        step("rowTap") { rule.onNodeWithText("Task a").performClick() }
        step("rowLong") { rule.onNodeWithText("Task a").performTouchInput { longClick() } }
        step("rowLongManual") {
            rule.onNodeWithText("Task a").performTouchInput {
                down(center); advanceEventTime(1_500); up()
            }
        }
        step("rowLongSemantic") { rule.onNodeWithText("Task a").performSemanticsAction(SemanticsActions.OnLongClick) }
        println("INTERACTION-PROBE $case -> $r")
    }

    @Test fun bareRowInColumn() = run("bareRowInColumn") { Column { Real() } }

    @Test fun bareRowInLazyColumn() = run("bareRowInLazyColumn") { LazyColumn { item { Real() } } }

    @Test fun newSwipeRowInLazyColumn() = run("newSwipeRowInLazyColumn") {
        LazyColumn {
            item {
                SwipeableTaskRow(SwipeAction.COMPLETE, SwipeAction.SNOOZE, true, { log += "swipe:$it" }, Modifier.testTag("row")) { Real() }
            }
        }
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Test fun syntheticNestedClickables() = run("syntheticNestedClickables") {
        Column {
            Surface(Modifier.fillMaxWidth().combinedClickable(onClick = { log += "open" }, onLongClick = { log += "long" })) {
                Row(Modifier.heightIn(min = 64.dp)) {
                    Box(
                        Modifier.size(48.dp).clip(CircleShape)
                            .clickable(role = Role.Checkbox, onClick = { log += "tick" }),
                    )
                    Text("Task a")
                }
            }
        }
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Test fun syntheticWithoutSurface() = run("syntheticWithoutSurface") {
        Column {
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).combinedClickable(onClick = { log += "open" }, onLongClick = { log += "long" })) {
                Box(Modifier.size(48.dp).clickable(role = Role.Checkbox, onClick = { log += "tick" }))
                Text("Task a")
            }
        }
    }
}
