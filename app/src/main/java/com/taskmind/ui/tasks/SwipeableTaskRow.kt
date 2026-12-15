package com.taskmind.ui.tasks

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.taskmind.core.SwipeDecision
import com.taskmind.prefs.UiPreferences.SwipeAction
import com.taskmind.ui.design.Radius
import com.taskmind.ui.design.Space
import kotlin.math.roundToInt

/**
 * A task row you can swipe.
 *
 * WHY THIS IS NOT MATERIAL'S SwipeToDismissBox ANY MORE (v1.42)
 *
 * The old row wrapped SwipeToDismissBox and did its work inside the state's
 * `confirmValueChange`, vetoing every change so the row sprang back. That
 * callback is a veto hook, not an "it was swiped" event: Material keeps the
 * first lambda for the row's lifetime (`rememberSwipeToDismissBoxState` does
 * not take keys), so it acted on the task and the swipe setting as they were
 * when the row was first drawn, and it can be asked more than once per swipe
 * (on reaching an edge and again on release). Swipe stopped being reliable.
 *
 * This row owns its gesture instead: a horizontal drag moves the row, the
 * colour and icon of the action show underneath, a tick of haptic feedback
 * says "let go now and it happens", and letting go past that point runs the
 * action exactly once with the task and setting as they are at that moment.
 * The row then springs back; whether it then leaves the list is up to the
 * list (a completed task leaves Today, a snoozed one may not).
 *
 * The rule for "far enough" is [SwipeDecision], which has its own tests.
 *
 * Swiping is off in selection mode, where a tap selects and a long press is
 * already taken. The same actions are offered to screen readers as custom
 * actions, so nobody needs the gesture to use them.
 */
@Composable
fun SwipeableTaskRow(
    rightAction: SwipeAction,
    leftAction: SwipeAction,
    enabled: Boolean,
    onAction: (SwipeAction) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    // Always the latest: a row drawn before the settings loaded, or before
    // the task last changed, acts on what is true now.
    val right by rememberUpdatedState(if (enabled) rightAction else SwipeAction.NONE)
    val left by rememberUpdatedState(if (enabled) leftAction else SwipeAction.NONE)
    val act by rememberUpdatedState(onAction)

    val density = LocalDensity.current.density
    val haptics = LocalHapticFeedback.current
    var width by remember { mutableFloatStateOf(0f) }
    var offset by remember { mutableFloatStateOf(0f) }

    val dragState = rememberDraggableState { delta ->
        val max = if (right != SwipeAction.NONE) width else 0f
        val min = if (left != SwipeAction.NONE) -width else 0f
        val before = offset
        val after = (before + delta).coerceIn(min, max)
        offset = after
        if (SwipeDecision.armed(before, width, density) != SwipeDecision.armed(after, width, density)) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    val canSwipe = enabled && (rightAction != SwipeAction.NONE || leftAction != SwipeAction.NONE)

    val a11y = buildList {
        if (enabled && rightAction != SwipeAction.NONE) {
            add(CustomAccessibilityAction(rightAction.label) { act(rightAction); true })
        }
        if (enabled && leftAction != SwipeAction.NONE && leftAction != rightAction) {
            add(CustomAccessibilityAction(leftAction.label) { act(leftAction); true })
        }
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
                    val side = SwipeDecision.onRelease(offset, velocity, width, density)
                    val action = when (side) {
                        SwipeDecision.Side.RIGHT -> right
                        SwipeDecision.Side.LEFT -> left
                        null -> SwipeAction.NONE
                    }
                    if (action != SwipeAction.NONE) act(action)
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
                    action = if (direction > 0) right else left,
                    armed = armed,
                    alignment = if (direction > 0) Alignment.CenterStart else Alignment.CenterEnd,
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
 * What shows behind the row as it moves.
 *
 * Colour carries the meaning before the icon is readable: green for done,
 * red for gone, neutral for everything reversible in between. It deepens
 * once the row is far enough out to act, so you can see the moment to let go.
 */
@Composable
private fun SwipeBackground(action: SwipeAction, armed: Boolean, alignment: Alignment) {
    val scheme = MaterialTheme.colorScheme
    val (colour, tint) = when (action) {
        SwipeAction.COMPLETE -> if (armed) scheme.primary to scheme.onPrimary else scheme.primaryContainer to scheme.onPrimaryContainer
        SwipeAction.DELETE -> if (armed) scheme.error to scheme.onError else scheme.errorContainer to scheme.onErrorContainer
        SwipeAction.SNOOZE -> if (armed) scheme.secondary to scheme.onSecondary else scheme.secondaryContainer to scheme.onSecondaryContainer
        SwipeAction.NONE -> Color.Transparent to Color.Transparent
    }
    val icon: ImageVector? = when (action) {
        SwipeAction.COMPLETE -> Icons.Filled.Check
        SwipeAction.DELETE -> Icons.Outlined.Delete
        SwipeAction.SNOOZE -> Icons.Outlined.Snooze
        SwipeAction.NONE -> null
    }

    // Rows are rounded cards inset from the screen edges; the colour sits
    // under the card, not across the whole width of the screen.
    Box(
        Modifier
            .fillMaxSize()
            .padding(horizontal = Space.edge)
            .padding(bottom = 2.dp)
            .clip(RoundedCornerShape(Radius.row))
            .background(colour)
            .padding(horizontal = Space.section),
        contentAlignment = alignment,
    ) {
        if (icon != null) {
            Icon(imageVector = icon, contentDescription = action.label, tint = tint)
        }
    }
}
