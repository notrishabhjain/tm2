package com.taskmind.ui.tasks

import android.app.Application
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import com.taskmind.core.TaskStatus
import com.taskmind.data.db.entity.TaskEntity
import com.taskmind.prefs.UiPreferences.SwipeAction
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * TEMPORARY: measures what the v1.41 swipe row (Material's SwipeToDismissBox
 * with the work done in confirmValueChange) actually did, so the v1.42 notes
 * say what was wrong rather than guess. Prints, never fails. Removed before
 * release.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LegacySwipeProbeTest {

    @get:Rule
    val rule = createComposeRule()

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun OldRow(
        rightAction: SwipeAction,
        leftAction: SwipeAction,
        onAction: (SwipeAction) -> Unit,
        modifier: Modifier,
        content: @Composable () -> Unit,
    ) {
        val state = rememberSwipeToDismissBoxState(
            confirmValueChange = { value ->
                when (value) {
                    SwipeToDismissBoxValue.StartToEnd -> onAction(rightAction)
                    SwipeToDismissBoxValue.EndToStart -> onAction(leftAction)
                    SwipeToDismissBoxValue.Settled -> Unit
                }
                false
            },
        )
        SwipeToDismissBox(
            state = state,
            modifier = modifier,
            enableDismissFromStartToEnd = rightAction != SwipeAction.NONE,
            enableDismissFromEndToStart = leftAction != SwipeAction.NONE,
            backgroundContent = {},
            content = { content() },
        )
    }

    private val now = System.currentTimeMillis()
    private val tasks = mutableStateListOf(
        TaskEntity(id = "a", title = "Task a", titleKey = "task a", createdAt = now, updatedAt = now),
    )
    private val rightSetting = mutableStateOf(SwipeAction.COMPLETE)
    private val fired = mutableListOf<Pair<TaskEntity, SwipeAction>>()

    private fun show() {
        rule.setContent {
            MaterialTheme {
                LazyColumn {
                    itemsIndexed(tasks, key = { _, t -> t.id }) { _, task ->
                        OldRow(rightSetting.value, SwipeAction.SNOOZE, { fired += task to it }, Modifier.testTag("row")) {
                            TaskRow(
                                task = task, selected = false, selectionMode = false, overdue = false,
                                onClick = {}, onLongClick = {}, onToggleComplete = {},
                            )
                        }
                    }
                }
            }
        }
    }

    private fun report(case: String) {
        println("LEGACY-PROBE $case -> " + fired.map { (t, a) -> "${t.title}/${t.status}:$a" })
    }

    @Test
    fun flick() {
        show()
        rule.onNodeWithTag("row").performTouchInput { swipeRight() }
        rule.waitForIdle()
        report("flick")
    }

    @Test
    fun slowHalfDrag() {
        show()
        rule.onNodeWithTag("row").performTouchInput {
            down(center)
            val step = width / 2f / 30f
            repeat(30) { moveBy(Offset(step, 0f), delayMillis = 16) }
            moveBy(Offset.Zero, delayMillis = 300)
            up()
        }
        rule.waitForIdle()
        report("slowHalfDrag")
    }

    @Test
    fun fastToTheEdge() {
        show()
        rule.onNodeWithTag("row").performTouchInput { swipeRight(startX = left, endX = right, durationMillis = 60) }
        rule.waitForIdle()
        report("fastToTheEdge")
    }

    @Test
    fun settingChangedAfterDraw() {
        show()
        rule.waitForIdle()
        rightSetting.value = SwipeAction.DELETE
        rule.waitForIdle()
        rule.onNodeWithTag("row").performTouchInput { swipeRight() }
        rule.waitForIdle()
        report("settingChangedAfterDraw(expect DELETE)")
    }

    @Test
    fun taskChangedAfterDraw() {
        show()
        rule.waitForIdle()
        tasks[0] = tasks[0].copy(title = "Renamed", status = TaskStatus.COMPLETED)
        rule.waitForIdle()
        rule.onNodeWithTag("row").performTouchInput { swipeRight() }
        rule.waitForIdle()
        report("taskChangedAfterDraw(expect Renamed/COMPLETED)")
    }
}
