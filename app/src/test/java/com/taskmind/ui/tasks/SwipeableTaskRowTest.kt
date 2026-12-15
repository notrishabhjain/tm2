package com.taskmind.ui.tasks

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import com.taskmind.core.TaskStatus
import com.taskmind.data.db.entity.TaskEntity
import com.taskmind.prefs.UiPreferences.SwipeAction
import com.taskmind.ui.today.DayRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Swipe on the real task rows, on the Android framework (Robolectric), with
 * the gestures a finger makes - v1.42. Each test composes the same rows the
 * Tasks tab and Today draw, inside a LazyColumn as they are on screen.
 *
 * A plain Application stands in for TaskMindApp: these tests are about the
 * rows, not the app's start-up work.
 *
 * NATIVE graphics, because the first and last rows of a section have mixed
 * corners (round outside, nearly square inside), and Compose hit-tests such
 * a shape with Path.op - which a phone does in Skia but Robolectric's default
 * "legacy" graphics does not implement, so every touch on those rows missed.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SwipeableTaskRowTest {

    @get:Rule
    val rule = createComposeRule()

    private val now = System.currentTimeMillis()

    private fun task(id: String, title: String = "Task $id", status: TaskStatus = TaskStatus.ACTIVE) = TaskEntity(
        id = id,
        title = title,
        titleKey = title.lowercase(),
        status = status,
        createdAt = now,
        updatedAt = now,
    )

    /** What the rows did, in order. */
    private val swiped = mutableListOf<Pair<TaskEntity, SwipeAction>>()
    private val opened = mutableListOf<String>()
    private val selected = mutableListOf<String>()
    private val ticked = mutableListOf<String>()

    private val rightSetting = mutableStateOf(SwipeAction.COMPLETE)
    private val leftSetting = mutableStateOf(SwipeAction.SNOOZE)
    private val selectionMode = mutableStateOf(false)
    private val tasks = mutableStateListOf(task("a"), task("b"), task("c"))

    /** The Tasks tab's rows, as TaskListScreen draws them. */
    private fun showTaskList() {
        rule.setContent {
            MaterialTheme {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    itemsIndexed(tasks, key = { _, t -> t.id }) { index, task ->
                        SwipeableTaskRow(
                            rightAction = rightSetting.value,
                            leftAction = leftSetting.value,
                            enabled = !selectionMode.value,
                            onAction = { action -> swiped += task to action },
                            modifier = Modifier.testTag("row-${task.id}"),
                        ) {
                            TaskRow(
                                task = task,
                                first = index == 0,
                                last = index == tasks.lastIndex,
                                selected = false,
                                selectionMode = selectionMode.value,
                                overdue = false,
                                onClick = { opened += task.id },
                                onLongClick = { selected += task.id },
                                onToggleComplete = { ticked += task.id },
                            )
                        }
                    }
                }
            }
        }
    }

    /** Today's rows, as TodayScreen draws them. */
    private fun showToday() {
        rule.setContent {
            MaterialTheme {
                LazyColumn {
                    itemsIndexed(tasks, key = { _, t -> "d-" + t.id }) { i, task ->
                        SwipeableTaskRow(
                            rightAction = rightSetting.value,
                            leftAction = leftSetting.value,
                            enabled = !selectionMode.value,
                            onAction = { action -> swiped += task to action },
                            modifier = Modifier.testTag("row-${task.id}"),
                        ) {
                            DayRow(
                                task = task,
                                first = i == 0,
                                last = i == tasks.lastIndex,
                                selected = false,
                                selectionMode = selectionMode.value,
                                onOpen = { opened += task.id },
                                onLongClick = { selected += task.id },
                                onDone = { ticked += task.id },
                                onOpenPerson = {},
                            )
                        }
                    }
                }
            }
        }
    }

    private fun actions() = swiped.map { (t, a) -> t.id to a }

    /** Everything the rows did, for a failure message that says where a touch went. */
    private fun everything() = "opened=$opened selected=$selected ticked=$ticked swiped=${actions()}"

    // ---------------------------------------------------------------- swipe

    @Test
    fun swipingRightRunsTheRightActionOnce() {
        showTaskList()
        rule.onNodeWithTag("row-b").performTouchInput { swipeRight() }
        rule.waitForIdle()
        assertEquals(listOf("b" to SwipeAction.COMPLETE), actions())
    }

    @Test
    fun swipingLeftRunsTheLeftActionOnce() {
        showTaskList()
        rule.onNodeWithTag("row-a").performTouchInput { swipeLeft() }
        rule.waitForIdle()
        assertEquals(listOf("a" to SwipeAction.SNOOZE), actions())
    }

    @Test
    fun aSlowThumbDragPastTheTriggerRuns() {
        showTaskList()
        rule.onNodeWithTag("row-c").performTouchInput {
            down(center)
            // Half the row's width, in small steps, the way a thumb moves.
            val step = width / 2f / 30f
            repeat(30) { moveBy(Offset(step, 0f), delayMillis = 16) }
            // Held still before letting go: no fling, distance alone decides.
            moveBy(Offset.Zero, delayMillis = 300)
            up()
        }
        rule.waitForIdle()
        assertEquals(listOf("c" to SwipeAction.COMPLETE), actions())
    }

    @Test
    fun aShortNudgeDoesNothingAndTheRowReturns() {
        showTaskList()
        rule.onNodeWithTag("row-a").performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset(3f, 0f), delayMillis = 32) }
            moveBy(Offset.Zero, delayMillis = 300)
            up()
        }
        rule.waitForIdle()
        assertEquals(emptyList<Pair<String, SwipeAction>>(), actions())
        rule.onNodeWithTag(SWIPE_BACKGROUND_TAG).assertDoesNotExistSafely()
    }

    @Test
    fun theRowSpringsBackAfterActing() {
        showTaskList()
        rule.onNodeWithTag("row-b").performTouchInput { swipeRight() }
        rule.waitForIdle()
        rule.onNodeWithTag(SWIPE_BACKGROUND_TAG).assertDoesNotExistSafely()
    }

    @Test
    fun swipingFastToTheEdgeStillRunsOnce() {
        showTaskList()
        rule.onNodeWithTag("row-a").performTouchInput { swipeRight(startX = left, endX = right, durationMillis = 60) }
        rule.waitForIdle()
        assertEquals(listOf("a" to SwipeAction.COMPLETE), actions())
    }

    @Test
    fun theSettingInForceNowIsUsedNotTheOneWhenTheRowWasDrawn() {
        showTaskList()
        rule.waitForIdle()
        rightSetting.value = SwipeAction.DELETE
        rule.waitForIdle()
        rule.onNodeWithTag("row-a").performTouchInput { swipeRight() }
        rule.waitForIdle()
        assertEquals(listOf("a" to SwipeAction.DELETE), actions())
    }

    @Test
    fun theTaskAsItIsNowIsUsedNotAsItWasWhenTheRowWasDrawn() {
        showTaskList()
        rule.waitForIdle()
        tasks[1] = tasks[1].copy(title = "Renamed", status = TaskStatus.COMPLETED)
        rule.waitForIdle()
        rule.onNodeWithTag("row-b").performTouchInput { swipeRight() }
        rule.waitForIdle()
        assertEquals(1, swiped.size)
        assertEquals("Renamed", swiped.single().first.title)
        assertEquals(TaskStatus.COMPLETED, swiped.single().first.status)
    }

    @Test
    fun aSideSetToNothingDoesNothing() {
        leftSetting.value = SwipeAction.NONE
        showTaskList()
        rule.onNodeWithTag("row-a").performTouchInput { swipeLeft() }
        rule.waitForIdle()
        assertEquals(emptyList<Pair<String, SwipeAction>>(), actions())
        rule.onNodeWithTag("row-a").performTouchInput { swipeRight() }
        rule.waitForIdle()
        assertEquals(listOf("a" to SwipeAction.COMPLETE), actions())
    }

    @Test
    fun noSwipeWhileSelecting() {
        selectionMode.value = true
        showTaskList()
        rule.onNodeWithTag("row-a").performTouchInput { swipeRight() }
        rule.waitForIdle()
        assertEquals(emptyList<Pair<String, SwipeAction>>(), actions())
    }

    @Test
    fun swipeComesBackWhenSelectionEnds() {
        selectionMode.value = true
        showTaskList()
        rule.waitForIdle()
        selectionMode.value = false
        rule.waitForIdle()
        rule.onNodeWithTag("row-a").performTouchInput { swipeRight() }
        rule.waitForIdle()
        assertEquals(listOf("a" to SwipeAction.COMPLETE), actions())
    }

    @Test
    fun todaysRowsSwipeToo() {
        showToday()
        rule.onNodeWithTag("row-b").performTouchInput { swipeRight() }
        rule.waitForIdle()
        rule.onNodeWithTag("row-c").performTouchInput { swipeLeft() }
        rule.waitForIdle()
        assertEquals(listOf("b" to SwipeAction.COMPLETE, "c" to SwipeAction.SNOOZE), actions())
    }

    /** Today's "To decide" card and the Inbox: a card with its own answers. */
    @Test
    fun aCardWithItsOwnAnswersSwipesAndStillOpens() {
        val log = mutableListOf<String>()
        rule.setContent {
            MaterialTheme {
                LazyColumn {
                    item {
                        SwipeRow(
                            right = Swipe("Add to list", Icons.Filled.Check, Swipe.Tone.POSITIVE) { log += "add" },
                            left = Swipe("Not a task", Icons.Outlined.Delete, Swipe.Tone.DESTRUCTIVE) { log += "drop" },
                            modifier = Modifier.testTag("card"),
                        ) {
                            Surface(onClick = { log += "open" }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                                Column(Modifier.padding(16.dp)) {
                                    Text("Send the deck")
                                    Button(onClick = { log += "button" }) { Text("Keep") }
                                }
                            }
                        }
                    }
                }
            }
        }
        rule.onNodeWithTag("card").performTouchInput { swipeRight() }
        rule.waitForIdle()
        rule.onNodeWithTag("card").performTouchInput { swipeLeft() }
        rule.waitForIdle()
        rule.onNodeWithText("Send the deck").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Keep").performClick()
        rule.waitForIdle()
        assertEquals(listOf("add", "drop", "open", "button"), log)
    }

    // ------------------------------------------- taps still work under it

    @Test
    fun tappingARowOpensIt() {
        showTaskList()
        rule.onNodeWithText("Task b").performClick()
        rule.waitForIdle()
        assertEquals(listOf("b"), opened)
        assertTrue(swiped.isEmpty())
    }

    @Test
    fun longPressingARowSelectsIt() {
        showTaskList()
        rule.onNodeWithText("Task c").performTouchInput { longClick() }
        rule.waitForIdle()
        assertEquals(everything(), listOf("c"), selected)
        assertTrue(swiped.isEmpty())
    }

    @Test
    fun theTickStillTicks() {
        showTaskList()
        tick("row-a").performClick()
        rule.waitForIdle()
        assertEquals(everything(), listOf("a"), ticked)
        assertTrue(opened.isEmpty())
    }

    @Test
    fun todaysTickStillTicks() {
        showToday()
        tick("row-c").performClick()
        rule.waitForIdle()
        assertEquals(everything(), listOf("c"), ticked)
        assertTrue(opened.isEmpty())
    }

    /** Tap, tick and long-press reach every row: first, middle and last. */
    @Test
    fun everyRowAnswersTouchesNotJustTheMiddleOne() {
        showTaskList()
        for (id in listOf("a", "b", "c")) {
            tick("row-$id").performClick()
            rule.onNodeWithText("Task $id").performClick()
            rule.onNodeWithText("Task $id").performTouchInput { longClick() }
            rule.waitForIdle()
        }
        assertEquals(everything(), listOf("a", "b", "c"), ticked)
        assertEquals(everything(), listOf("a", "b", "c"), opened)
        assertEquals(everything(), listOf("a", "b", "c"), selected)
        assertTrue(everything(), swiped.isEmpty())
    }

    // ------------------------------------------------------ screen readers

    @Test
    fun screenReadersGetTheSameActions() {
        showTaskList()
        val node = rule.onNodeWithTag("row-a").fetchSemanticsNode()
        val custom = node.config[SemanticsActions.CustomActions]
        assertEquals(listOf("Complete", "Snooze a day"), custom.map { it.label })
        custom.first { it.label == "Snooze a day" }.action()
        assertEquals(listOf("a" to SwipeAction.SNOOZE), actions())
    }

    private fun tick(rowTag: String) = rule.onNode(
        SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox) and hasAnyAncestor(hasTestTag(rowTag)),
    )

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertDoesNotExistSafely() {
        // The background is only drawn while the row is away from rest.
        assertDoesNotExist()
    }
}
