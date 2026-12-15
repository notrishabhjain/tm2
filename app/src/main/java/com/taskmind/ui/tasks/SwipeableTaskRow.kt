package com.taskmind.ui.tasks

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Snooze
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.taskmind.core.SwipeDecision
import com.taskmind.prefs.UiPreferences.SwipeAction
import com.taskmind.ui.design.Radius
import com.taskmind.ui.design.Space
import kotlin.math.roundToInt

/**
 * One side of a swipe (v1.42): what it is called, how it looks, what it does.
 *
 * [label] is also what a screen reader offers in the row's actions menu.
 */
class Swipe(
    val label: String,
    val icon: ImageVector,
    val tone: Tone,
    val act: () -> Unit,
) {
    /** Green for done or yes, red for gone, neutral for reversible. */
    enum class Tone { POSITIVE, DESTRUCTIVE, NEUTRAL }
}

/** The swipe a task-list setting stands for, or null for "Nothing". */
fun SwipeAction.toSwipe(act: () -> Unit): Swipe? = when (this) {
    SwipeAction.COMPLETE -> Swipe(label, Icons.Filled.Check, Swipe.Tone.POSITIVE, act)
    SwipeAction.DELETE -> Swipe(label, Icons.Outlined.Delete, Swipe.Tone.DESTRUCTIVE, act)
    SwipeAction.SNOOZE -> Swipe(label, Icons.Outlined.Snooze, Swipe.Tone.NEUTRAL, act)
    SwipeAction.NONE -> null
}

/**
 * A task row you can swipe, doing what Settings says each direction does.
 *
 * The task list, Today and a person's page all use this; cards with their
 * own answers (Today's "To decide", the Inbox) use [SwipeRow] directly.
 */
@Composable
fun SwipeableTaskRow(
    rightAction: SwipeAction,
    leftAction: SwipeAction,
    enabled: Boolean,
    onAction: (SwipeAction) -> Unit,
    modifier: Modifier = Modifier,
    /** Where the row's card sits inside the full-width row. */
    inset: PaddingValues = PaddingValues(horizontal = Space.edge),
    corner: Dp = Radius.row,
    content: @Composable () -> Unit,
) {
    SwipeRow(
        right = rightAction.toSwipe { onAction(rightAction) },
        left = leftAction.toSwipe { onAction(leftAction) },
        enabled = enabled,
        modifier = modifier,
        inset = inset,
        corner = corner,
        content = content,
    )
}

/**
 * Anything you can swipe left or right to act on (v1.42).
 *
 * WHY THIS IS NOT MATERIAL'S SwipeToDismissBox ANY MORE
 *
 * Up to 1.41 the task rows wrapped SwipeToDismissBox and did their work inside
 * its `confirmValueChange`, vetoing every change so the row sprang back. A
 * probe of the old row on the real rows (run in CI while building 1.42)
 * showed what that cost: Material keeps the first callback for the row's lifetime, so a swipe
 * acted on the task and on the swipe setting as they were when the row was
 * first drawn - a changed setting was ignored, and a second snooze set the
 * same date as the first, so nothing happened. And only Today's "Your day"
 * rows could be swiped at all; the "To decide" card, suggestions, "Waiting
 * on", the Inbox and a person's tasks could not.
 *
 * This row owns its gesture. A horizontal drag moves it, the colour and icon
 * of the action show underneath, a buzz says "let go now and it happens",
 * and letting go past that point runs the action once, with everything as it
 * is at that moment. The row then springs back; whether it leaves the list is
 * up to the list. The rule for "far enough" is [SwipeDecision], tested on
 * its own; the gesture is tested on the real rows in SwipeableTaskRowTest.
 *
 * Taps, long presses and the buttons inside still work: a drag only starts
 * once a finger has clearly moved sideways. Off in selection mode. The same
 * actions are offered to screen readers as custom actions.
 */
@Composable
fun SwipeRow(
    right: Swipe?,
    left: Swipe?,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    /** Where the card sits inside the row, so the colour sits under the card. */
    inset: PaddingValues = PaddingValues(horizontal = Space.edge),
    corner: Dp = Radius.row,
    content: @Composable () -> Unit,
) {
    // Always the latest: a row drawn before the settings loaded, or before
    // the task last changed, acts on what is true now.
    val rightNow by rememberUpdatedState(if (enabled) right else null)
    val leftNow by rememberUpdatedState(if (enabled) left else null)

    val density = LocalDensity.current.density
    val haptics = LocalHapticFeedback.current
    var width by remember { mutableFloatStateOf(0f) }
    var offset by remember { mutableFloatStateOf(0f) }

    val dragState = rememberDraggableState { delta ->
        val max = if (rightNow != null) width else 0f
        val min = if (leftNow != null) -width else 0f
        val before = offset
        val after = (before + delta).coerceIn(min, max)
        offset = after
        if (SwipeDecision.armed(before, width, density) != SwipeDecision.armed(after, width, density)) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    val canSwipe = enabled && (right != null || left != null)
    val a11y = if (!enabled) {
        emptyList()
    } else {
        listOfNotNull(right, left?.takeIf { it.label != right?.label })
            .map { swipe -> CustomAccessibilityAction(swipe.label) { swipe.act(); true } }
    }

    Box(
        modifier
            .onSizeChanged { width = it.width.toFloat() }
            .semantics { if (a11y.isNotEmpty()) customActions = a11y }
            .draggable(
                state = dragState,
                orientation = Orientation.Horizontal,
                enabled = canSwipe,
                onDragStopped = { velocity ->
                    val chosen = when (SwipeDecision.onRelease(offset, velocity, width, density)) {
                        SwipeDecision.Side.RIGHT -> rightNow
                        SwipeDecision.Side.LEFT -> leftNow
                        null -> null
                    }
                    chosen?.act?.invoke()
                    // Spring home. Holding the drag lock means a new touch
                    // takes over cleanly instead of fighting the animation.
                    dragState.drag(MutatePriority.Default) {
                        animate(
                            initialValue = offset,
                            targetValue = 0f,
                            animationSpec = spring(stiffness = 500f),
                        ) { value, _ -> offset = value }
                    }
                },
            ),
    ) {
        val direction by remember { derivedStateOf { if (offset > 0f) 1 else if (offset < 0f) -1 else 0 } }
        val armed by remember { derivedStateOf { SwipeDecision.armed(offset, width, density) } }
        if (direction != 0) {
            Box(Modifier.matchParentSize().testTag(SWIPE_BACKGROUND_TAG)) {
                SwipeBackground(
                    swipe = if (direction > 0) rightNow else leftNow,
                    armed = armed,
                    alignment = if (direction > 0) Alignment.CenterStart else Alignment.CenterEnd,
                    inset = inset,
                    corner = corner,
                )
            }
        }
        Box(Modifier.offset { IntOffset(offset.roundToInt(), 0) }) {
            content()
        }
    }
}

/** Test tag on the colour behind a moving row. */
internal const val SWIPE_BACKGROUND_TAG = "swipe-background"

/**
 * What shows behind the row as it moves. The colour deepens once the row is
 * far enough out to act, so you can see the moment to let go.
 */
@Composable
private fun SwipeBackground(swipe: Swipe?, armed: Boolean, alignment: Alignment, inset: PaddingValues, corner: Dp) {
    if (swipe == null) return
    val scheme = MaterialTheme.colorScheme
    val (colour, tint) = when (swipe.tone) {
        Swipe.Tone.POSITIVE -> if (armed) scheme.primary to scheme.onPrimary else scheme.primaryContainer to scheme.onPrimaryContainer
        Swipe.Tone.DESTRUCTIVE -> if (armed) scheme.error to scheme.onError else scheme.errorContainer to scheme.onErrorContainer
        Swipe.Tone.NEUTRAL -> if (armed) scheme.secondary to scheme.onSecondary else scheme.secondaryContainer to scheme.onSecondaryContainer
    }
    Box(
        Modifier
            .fillMaxSize()
            .padding(inset)
            .clip(RoundedCornerShape(corner))
            .background(colour)
            .padding(horizontal = Space.section),
        contentAlignment = alignment,
    ) {
        Icon(imageVector = swipe.icon, contentDescription = swipe.label, tint = tint)
    }
}
