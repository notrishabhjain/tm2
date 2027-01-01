package com.taskmind.notify

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.taskmind.MainActivity
import com.taskmind.R
import com.taskmind.widget.WidgetLook
import com.taskmind.core.Brief
import com.taskmind.core.WeeklyReview
import com.taskmind.intake.AlertCopy
import com.taskmind.intake.TaskAlert
import com.taskmind.tagging.AutoTagger
import com.taskmind.intake.TaskCreatedNotifier
import java.util.concurrent.atomic.AtomicInteger

/**
 * Spec 17.3 - notifications the app itself posts.
 *
 * SILENT BY DEFAULT. Failure mode 3 was two services posting a progress
 * notification on every short-timer invocation, and the app buzzing all day
 * until it was uninstalled.
 *
 * The only notifications with sound are: a task was created (its own
 * notification, the moment it is made; the sound at most once a minute) and a
 * reminder fired. There is no notification for "processing", "syncing",
 * "checking", or any failure that will be retried - those live in the
 * activity log and on the status screen.
 */
class Notifier(private val context: Context) : TaskCreatedNotifier {

    private val manager = NotificationManagerCompat.from(context)

    @Volatile private var lastTaskAlertAt = 0L

    /**
     * Reset when the review screen is opened, so the count reflects what is
     * actually waiting rather than everything ever proposed.
     */
    private val pendingReviewNotices = AtomicInteger(0)

    fun ensureChannels() {
        val system = context.getSystemService(NotificationManager::class.java) ?: return

        system.createNotificationChannel(
            NotificationChannel(CHANNEL_TASKS, "Tasks captured", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "A commitment was found in a message or a call and added to your list."
            },
        )
        system.createNotificationChannel(
            NotificationChannel(CHANNEL_PRIORITY, "Priority tasks", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "A task from a person or group you marked as a priority. Shown at once, on top of the screen."
            },
        )
        system.createNotificationChannel(
            NotificationChannel(CHANNEL_REVIEW, "Needs review", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Something was found that is not certain enough to add without you seeing it."
            },
        )
        system.createNotificationChannel(
            NotificationChannel(CHANNEL_REMINDERS, "Reminders", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Reminders you set on a task."
            },
        )
        // Low importance and no sound: a foreground service notification is a
        // legal requirement, not a message to the user.
        system.createNotificationChannel(
            NotificationChannel(CHANNEL_SERVICE, "Background activity", NotificationManager.IMPORTANCE_MIN).apply {
                description = "Shown only while TaskMind is doing bounded background work."
                setShowBadge(false)
            },
        )
        system.createNotificationChannel(
            NotificationChannel(CHANNEL_BRIEF, "Daily brief", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "The morning brief, the evening wrap-up and the weekly look back. Sent only when there is something in them."
            },
        )
        // v1.39: each kind of notification has its own switch in Android
        // settings, so turning off one does not silence the others.
        system.createNotificationChannel(
            NotificationChannel(CHANNEL_FOLLOWUPS, "Follow-ups", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "People whose promises to you are late, and \"anything you agreed?\" after a call or a meeting."
            },
        )
        system.createNotificationChannel(
            NotificationChannel(CHANNEL_CALLER, "Caller briefing", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "While a saved contact is calling: what you owe each other and the last thing said."
            },
        )
        system.createNotificationChannel(
            NotificationChannel(CHANNEL_UPDATES, "App updates", NotificationManager.IMPORTANCE_LOW).apply {
                description = "A new version of TaskMind is available."
                setShowBadge(false)
            },
        )
    }

    private fun canPost(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    /**
     * Why notifications are or are not reaching the phone.
     *
     * "I get no notifications" has at least four causes that look identical
     * from inside the app: the runtime permission, the app-level toggle, a
     * per-channel block, and a channel the OEM launcher silenced. HyperOS in
     * particular lets a channel be switched off in a screen the app never sees.
     * Guessing between them wasted a round trip, so the app now reads all four.
     */
    data class Diagnosis(
        val permissionGranted: Boolean,
        val notificationsEnabled: Boolean,
        val channelImportance: Map<String, Int>,
        val blockedChannels: List<String>,
    ) {
        val healthy: Boolean
            get() = permissionGranted && notificationsEnabled && blockedChannels.isEmpty()

        fun explain(): String = when {
            !permissionGranted ->
                "The notification permission is not granted. Grant it in Android settings."
            !notificationsEnabled ->
                "Notifications are switched off for TaskMind as a whole, in Android settings."
            blockedChannels.isNotEmpty() ->
                "These notification categories are switched off: ${blockedChannels.joinToString()}. " +
                    "On Xiaomi/HyperOS this is a per-category switch inside the app's notification " +
                    "settings, separate from the main toggle."
            else -> "Notifications are enabled and no category is blocked."
        }
    }

    fun diagnose(): Diagnosis {
        val system = context.getSystemService(NotificationManager::class.java)
        val importance = mutableMapOf<String, Int>()
        val blocked = mutableListOf<String>()
        for (id in listOf(CHANNEL_TASKS, CHANNEL_PRIORITY, CHANNEL_REMINDERS, CHANNEL_FOLLOWUPS, CHANNEL_CALLER)) {
            val channel = runCatching { system?.getNotificationChannel(id) }.getOrNull()
            val value = channel?.importance ?: NotificationManager.IMPORTANCE_UNSPECIFIED
            importance[id] = value
            if (channel != null && value == NotificationManager.IMPORTANCE_NONE) blocked += id
        }
        return Diagnosis(
            permissionGranted = canPost(),
            notificationsEnabled = runCatching { manager.areNotificationsEnabled() }.getOrDefault(false),
            channelImportance = importance,
            blockedChannels = blocked,
        )
    }

    /** Called when the review inbox is opened: the backlog has been seen. */
    fun clearReviewNotice() {
        pendingReviewNotices.set(0)
        runCatching { manager.cancel(ID_REVIEW_SUMMARY) }
    }

    /** Posts one notification on demand, and says whether the system took it. */
    fun postTest(): String {
        val diagnosis = diagnose()
        if (!diagnosis.healthy) return diagnosis.explain()
        val notification = NotificationCompat.Builder(context, CHANNEL_TASKS)
            .setSmallIcon(R.drawable.ic_stat_taskmind)
            .setColor(context.getColor(WidgetLook.accent(context)))
            .setContentTitle("TaskMind test notification")
            .setContentText("If you can see this, task notifications will reach you.")
            .setContentIntent(contentIntent(ROUTE_TASKS))
            .setAutoCancel(true)
            .build()
        return runCatching {
            manager.notify(ID_TEST, notification)
            "Posted. If nothing appeared, the block is outside the app - check TaskMind's " +
                "notification categories in Android settings."
        }.getOrElse { "The system refused it: ${it.message ?: it.toString()}" }
    }

    private fun contentIntent(route: String?): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            route?.let { putExtra(MainActivity.EXTRA_ROUTE, it) }
        }
        return PendingIntent.getActivity(
            context,
            route.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /**
     * Spec 7.7 / 17.3: notify if and only if a task was actually created.
     *
     * Every task gets its own notification the moment it is made, with
     * buttons that settle it (see [AlertCopy.actions]). Tasks used to be collapsed into one summary per
     * five minutes, so the second task in that window arrived silently and
     * without buttons - which reads as "the notification came late". Only the
     * sound is rationed now: a busy minute buzzes once, and the rest arrive
     * quietly beside it. Android bundles them once there are several.
     */
    override suspend fun onTaskCreated(taskId: String, title: String, alert: TaskAlert) {
        if (!canPost()) return
        val now = System.currentTimeMillis()
        // A priority task always alerts; the rest share the one buzz a minute.
        val quiet = !alert.priority && now - lastTaskAlertAt < TASK_ALERT_GAP_MILLIS
        if (!quiet) lastTaskAlertAt = now
        val id = taskNotificationId(taskId)
        postSafely(id, taskNotification(taskId, title, quiet, alert))
        alerts[id] = alert
        refreshCapturedSummary(posted = if (alert.priority) null else id to title)
    }

    /**
     * What each showing task notification was posted with, so a reworded
     * title (see [refineTask]) keeps its buttons and its heading. Lost with
     * the process, which only costs a refined notification its details.
     */
    private val alerts = java.util.concurrent.ConcurrentHashMap<Int, TaskAlert>()

    /**
     * The model reworded a task the phone read first. If its notification is
     * still showing it says the better words now - silently, since it is not
     * news.
     */
    fun refineTask(taskId: String, title: String) {
        if (!canPost()) return
        val id = taskNotificationId(taskId)
        if (!isShowing(id)) return
        val alert = alerts[id] ?: TaskAlert()
        postSafely(id, taskNotification(taskId, title, quiet = true, alert = alert))
        refreshCapturedSummary(posted = if (alert.priority) null else id to title)
    }

    /**
     * The task was dealt with - in the app, from a button, or the model found
     * no task after all: its notification goes, and the bundle's count with it.
     */
    fun withdrawTask(taskId: String) {
        val id = taskNotificationId(taskId)
        alerts.remove(id)
        runCatching { manager.cancel(id) }
        refreshCapturedSummary(removed = id)
    }

    /**
     * Two or more captured tasks showing are bundled under one line ("3 new
     * tasks") that lists them, instead of a column of separate cards. Android
     * only bundles a group that has a summary, and leaves the summary behind
     * when the app cancels the tasks under it, so it is rebuilt from what is
     * actually showing every time one comes or goes. Posting and cancelling
     * reach the system a moment later than the call returns, so the one just
     * [posted] or [removed] is counted by hand.
     */
    private fun refreshCapturedSummary(posted: Pair<Int, String>? = null, removed: Int? = null) {
        val system = context.getSystemService(NotificationManager::class.java) ?: return
        data class Shown(val id: Int, val at: Long, val text: CharSequence?)
        val active = runCatching {
            system.activeNotifications
                .filter { it.id != ID_TASK_SUMMARY && it.id != removed && it.notification.group == GROUP_CAPTURED }
                .map { Shown(it.id, it.postTime, it.notification.extras.getCharSequence(Notification.EXTRA_TEXT)) }
        }.getOrDefault(emptyList())
        val showing = if (posted == null) {
            active
        } else {
            active.filter { it.id != posted.first } + Shown(posted.first, System.currentTimeMillis(), posted.second)
        }
        if (showing.size < 2) {
            runCatching { manager.cancel(ID_TASK_SUMMARY) }
            return
        }
        val heading = "${showing.size} new tasks"
        val style = NotificationCompat.InboxStyle().setBigContentTitle(heading)
        showing.sortedByDescending { it.at }.take(6).forEach { shown ->
            if (!shown.text.isNullOrBlank()) style.addLine(shown.text)
        }
        if (showing.size > 6) style.setSummaryText("and ${showing.size - 6} more")
        val summary = NotificationCompat.Builder(context, CHANNEL_TASKS)
            .setSmallIcon(R.drawable.ic_stat_taskmind)
            .setColor(context.getColor(WidgetLook.accent(context)))
            .setContentTitle(heading)
            .setContentText("Tap one to see it, or settle it from its buttons")
            .setStyle(style)
            .setGroup(GROUP_CAPTURED)
            .setGroupSummary(true)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .setSilent(true)
            .setContentIntent(contentIntent(ROUTE_TASKS))
            .setAutoCancel(true)
            .build()
        postSafely(ID_TASK_SUMMARY, summary)
    }

    /**
     * v1.37: the alert says who it is from and when it is due, and the
     * expanded view shows their words, so most tasks can be judged from the
     * notification alone without opening the app.
     */
    private fun taskNotification(taskId: String, title: String, quiet: Boolean, alert: TaskAlert = TaskAlert()): Notification {
        val id = taskNotificationId(taskId)
        val heading = AlertCopy.heading(alert, alert.dueAt?.let { com.taskmind.ui.components.DateFormats.due(it) })
        val body = buildString {
            append(title)
            alert.evidence?.takeIf { it.isNotBlank() }?.let { append("\n\n\u201c").append(it.take(300)).append("\u201d") }
        }
        val builder = NotificationCompat.Builder(context, if (alert.priority) CHANNEL_PRIORITY else CHANNEL_TASKS)
            .setSmallIcon(R.drawable.ic_stat_taskmind)
            .setColor(context.getColor(WidgetLook.accent(context)))
            .setContentTitle(heading)
            .setContentText(title)
            .setPriority(if (alert.priority) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(contentIntent("$ROUTE_TASK_DETAIL/$taskId"))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setSilent(quiet)
        // Where and when it was said, in the notification's header.
        alert.source?.let { builder.setSubText(it) }
        alert.at?.let { builder.setWhen(it).setShowWhen(true) }
        // A priority task stands on its own; the rest bundle once there are several.
        if (!alert.priority) builder.setGroup(GROUP_CAPTURED)
        AlertCopy.actions(alert).forEach { builder.addAction(taskAction(receiverAction(it), taskId, id, it.label)) }
        return builder.build()
    }

    private fun receiverAction(action: AlertCopy.Action): String = when (action) {
        AlertCopy.Action.ADD, AlertCopy.Action.KEEP -> TaskActionReceiver.ACTION_ADD
        AlertCopy.Action.DONE -> TaskActionReceiver.ACTION_DONE
        AlertCopy.Action.THEIRS -> TaskActionReceiver.ACTION_THEIRS
        AlertCopy.Action.MINE -> TaskActionReceiver.ACTION_MINE
        AlertCopy.Action.NOT_A_TASK -> TaskActionReceiver.ACTION_NOT_MINE
    }

    private fun isShowing(id: Int): Boolean = runCatching {
        context.getSystemService(NotificationManager::class.java)?.activeNotifications?.any { it.id == id } ?: false
    }.getOrDefault(false)

    /** One notification per task, in a range no fixed id or reminder id reaches. */
    private fun taskNotificationId(taskId: String): Int = TASK_ID_BASE + Math.floorMod(taskId.hashCode(), TASK_ID_RANGE)

    /**
     * Something was found but is not certain enough to assert.
     *
     * Deliberately silent since v1.21. Every maybe used to raise a
     * notification the moment it was found, so a busy group buzzed the phone
     * all day with things that were mostly not worth a task. Maybes now wait
     * for the 18:30 digest, which counts them in one notification (see
     * [postBrief]); the Digest tab's badge shows them in the meantime.
     */
    override suspend fun onReviewProposed(reviewId: String, title: String) {
        pendingReviewNotices.incrementAndGet()
    }

    /**
     * A reminder says why it matters - when it is due and who it is with -
     * and takes the place of the task's earlier notification instead of
     * stacking a second card for the same task (v1.39). For a promise someone
     * made the user, the middle button drafts the nudge.
     */
    fun postReminder(task: com.taskmind.data.db.entity.TaskEntity) {
        if (!canPost()) return
        val id = taskNotificationId(task.id)
        alerts.remove(id)
        val waiting = com.taskmind.core.WaitingOn.matches(task.title, task.tags)
        val from = AlertCopy.from(task.sourceType, task.sourceLabel)
        val line = AlertCopy.reminderLine(
            due = task.dueAt?.let { com.taskmind.ui.components.DateFormats.due(it) },
            from = from,
            source = AlertCopy.source(task.sourceType, task.sourceApp),
            waiting = waiting,
        )
        val body = listOfNotNull(line, task.notes?.takeIf { it.isNotBlank() }).joinToString("\n\n")
        val builder = NotificationCompat.Builder(context, CHANNEL_REMINDERS)
            .setSmallIcon(R.drawable.ic_stat_taskmind)
            .setColor(context.getColor(WidgetLook.accent(context)))
            .setContentTitle(task.title)
            .setContentText(line)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(contentIntent("$ROUTE_TASK_DETAIL/${task.id}"))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .addAction(taskAction(TaskActionReceiver.ACTION_DONE, task.id, id, "Done"))
        val person = AutoTagger.parseLabel(task.sourceType, task.sourceLabel).person
        if (waiting && person != null) {
            builder.addAction(
                NotificationCompat.Action(
                    R.drawable.ic_stat_taskmind,
                    "Nudge ${com.taskmind.core.PersonMatch.firstName(person)}",
                    contentIntent("${MainActivity.ROUTE_TWIN}|nudge:${task.id}"),
                ),
            )
        } else {
            builder.addAction(taskAction(TaskActionReceiver.ACTION_SNOOZE_HOUR, task.id, id, "In 1 hour"))
        }
        builder.addAction(taskAction(TaskActionReceiver.ACTION_TOMORROW, task.id, id, "Tomorrow"))
        postSafely(id, builder.build())
        refreshCapturedSummary(removed = id)
    }

    /**
     * Replaces a capture notification after "Not mine", offering to stop the
     * group it came from. Silent: it answers a tap, it is not news.
     */
    fun offerGroupMute(notificationId: Int, group: String) {
        if (!canPost()) return
        val intent = Intent(context, TaskActionReceiver::class.java)
            .setAction(TaskActionReceiver.ACTION_MUTE_GROUP)
            .putExtra(TaskActionReceiver.EXTRA_GROUP, group)
            .putExtra(TaskActionReceiver.EXTRA_NOTIFICATION_ID, notificationId)
        val mute = PendingIntent.getBroadcast(
            context,
            ("mute:$group").hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_TASKS)
            .setSmallIcon(R.drawable.ic_stat_taskmind)
            .setColor(context.getColor(WidgetLook.accent(context)))
            .setContentTitle("Removed")
            .setContentText("Stop creating tasks from \"$group\"?")
            .setSilent(true)
            .setAutoCancel(true)
            .setTimeoutAfter(MUTE_OFFER_TIMEOUT_MILLIS)
            .addAction(NotificationCompat.Action(R.drawable.ic_stat_taskmind, "Stop watching this group", mute))
            .build()
        postSafely(notificationId, notification)
    }

    /**
     * The morning brief or the evening wrap-up.
     *
     * The evening one carries the only button that acts on many tasks at
     * once: everything still open today moves to tomorrow, so it becomes a
     * plan instead of tomorrow's overdue list.
     */
    fun postBrief(kind: Brief.Kind, message: Brief.Message) {
        if (!canPost()) return
        val id = if (kind == Brief.Kind.MORNING) ID_BRIEF_MORNING else ID_BRIEF_EVENING
        val style = NotificationCompat.InboxStyle().setBigContentTitle(message.title)
        message.lines.forEach { style.addLine(it) }
        // With maybes waiting, the tap goes where the decision is.
        val tap = when {
            message.maybes > 0 -> ROUTE_REVIEW
            message.missed > 0 && message.slipped == 0 -> ROUTE_MISSED
            else -> ROUTE_TASKS
        }
        val builder = NotificationCompat.Builder(context, CHANNEL_BRIEF)
            .setSmallIcon(R.drawable.ic_stat_taskmind)
            .setColor(context.getColor(WidgetLook.accent(context)))
            .setContentTitle(if (kind == Brief.Kind.MORNING) "Your day" else "Before you stop")
            .setContentText(message.title)
            .setStyle(style)
            .setContentIntent(contentIntent(tap))
            .setAutoCancel(true)
        if (kind == Brief.Kind.EVENING && message.slipped > 0) {
            val intent = Intent(context, TaskActionReceiver::class.java)
                .setAction(TaskActionReceiver.ACTION_MOVE_SLIPPED)
                .putExtra(TaskActionReceiver.EXTRA_NOTIFICATION_ID, id)
            val move = PendingIntent.getBroadcast(
                context,
                ID_BRIEF_EVENING,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(NotificationCompat.Action(R.drawable.ic_stat_taskmind, "Move all to tomorrow", move))
        }
        if (kind == Brief.Kind.EVENING && message.maybes > 0) {
            builder.addAction(
                NotificationCompat.Action(R.drawable.ic_stat_taskmind, "Look at ${message.maybes} maybes", contentIntent(ROUTE_REVIEW)),
            )
        }
        if (kind == Brief.Kind.EVENING && message.missed > 0) {
            builder.addAction(
                NotificationCompat.Action(R.drawable.ic_stat_taskmind, "Did I miss anything?", contentIntent(ROUTE_MISSED)),
            )
        }
        if (kind == Brief.Kind.MORNING) {
            builder.addAction(
                NotificationCompat.Action(R.drawable.ic_stat_taskmind, "Plan my day", contentIntent("${MainActivity.ROUTE_TWIN}|plan")),
            )
        }
        postSafely(id, builder.build())
    }

    /**
     * People whose promises to the user have aged, once a day. The button
     * drafts a nudge for the first; nothing is ever sent from here.
     */
    fun postChase(lines: List<String>, firstTaskId: String, firstPerson: String) {
        if (!canPost() || lines.isEmpty()) return
        val style = NotificationCompat.InboxStyle().setBigContentTitle(
            if (lines.size == 1) "Waiting on $firstPerson" else "Waiting on ${lines.size} people",
        )
        lines.forEach { style.addLine(it) }
        val notification = NotificationCompat.Builder(context, CHANNEL_FOLLOWUPS)
            .setSmallIcon(R.drawable.ic_stat_taskmind)
            .setColor(context.getColor(WidgetLook.accent(context)))
            .setContentTitle(if (lines.size == 1) "Waiting on $firstPerson" else "Waiting on ${lines.size} people")
            .setContentText(lines.first())
            .setStyle(style)
            .setContentIntent(contentIntent(MainActivity.ROUTE_TWIN))
            .addAction(
                NotificationCompat.Action(
                    R.drawable.ic_stat_taskmind,
                    "Draft a nudge to $firstPerson",
                    contentIntent("${MainActivity.ROUTE_TWIN}|nudge:$firstTaskId"),
                ),
            )
            .setAutoCancel(true)
            .build()
        postSafely(ID_CHASE, notification)
    }

    /** Right after a call no recording will cover: one tap to say what was agreed. */
    fun postCallFollowUp(who: String) {
        if (!canPost()) return
        val dump = contentIntent("${MainActivity.ROUTE_DUMP}|From the call with $who: ")
        val notification = NotificationCompat.Builder(context, CHANNEL_FOLLOWUPS)
            .setSmallIcon(R.drawable.ic_stat_taskmind)
            .setColor(context.getColor(WidgetLook.accent(context)))
            .setContentTitle("Anything you agreed with $who?")
            .setContentText("Say it in 20 seconds and it becomes tasks.")
            .setContentIntent(dump)
            .addAction(NotificationCompat.Action(R.drawable.ic_stat_taskmind, "Note it", dump))
            .setAutoCancel(true)
            .setTimeoutAfter(2 * 60 * 60 * 1000L)
            .build()
        postSafely(ID_CALL_AFTER, notification)
    }

    /** Before a meeting: what is open with the people in it. */
    fun postMeetingPrep(title: String, lines: List<String>) {
        if (!canPost()) return
        val style = NotificationCompat.InboxStyle().setBigContentTitle("Before \"$title\"")
        lines.forEach { style.addLine(it) }
        val notification = NotificationCompat.Builder(context, CHANNEL_REMINDERS)
            .setSmallIcon(R.drawable.ic_stat_taskmind)
            .setColor(context.getColor(WidgetLook.accent(context)))
            .setContentTitle("Before \"$title\"")
            .setContentText(if (lines.size == 1) lines.single() else "${lines.size} open items with the people in it")
            .setStyle(style)
            .setContentIntent(contentIntent(ROUTE_TASKS))
            .setAutoCancel(true)
            .build()
        postSafely(ID_MEETING_PREP, notification)
    }

    /** While someone is calling: what is open between you, and the last thing said (v1.33). */
    fun postCallBrief(person: String, lines: List<String>) {
        if (!canPost() || lines.isEmpty()) return
        val style = NotificationCompat.InboxStyle().setBigContentTitle("$person is calling")
        lines.forEach { style.addLine(it) }
        val notification = NotificationCompat.Builder(context, CHANNEL_CALLER)
            .setSmallIcon(R.drawable.ic_stat_taskmind)
            .setColor(context.getColor(WidgetLook.accent(context)))
            .setContentTitle("$person is calling")
            .setContentText(lines.first())
            .setStyle(style)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(contentIntent(MainActivity.ROUTE_PERSON_PREFIX + android.net.Uri.encode(person)))
            .setAutoCancel(true)
            .setTimeoutAfter(10 * 60 * 1000L)
            .build()
        postSafely(ID_CALL_BRIEF, notification)
    }

    /** After a meeting: one tap to note what was agreed. */
    fun postMeetingFollowUp(title: String) {
        if (!canPost()) return
        val dump = contentIntent("${MainActivity.ROUTE_DUMP}|From \"$title\": ")
        val notification = NotificationCompat.Builder(context, CHANNEL_FOLLOWUPS)
            .setSmallIcon(R.drawable.ic_stat_taskmind)
            .setColor(context.getColor(WidgetLook.accent(context)))
            .setContentTitle("Anything you agreed in \"$title\"?")
            .setContentText("Say it in 20 seconds and it becomes tasks.")
            .setContentIntent(dump)
            .addAction(NotificationCompat.Action(R.drawable.ic_stat_taskmind, "Note it", dump))
            .setAutoCancel(true)
            .build()
        postSafely(ID_MEETING_AFTER, notification)
    }

    /** Sunday's look back at the week. */
    fun postWeekly(summary: WeeklyReview.Summary, ruleIdeas: Int = 0, stale: Int = 0) {
        if (!canPost()) return
        val style = NotificationCompat.InboxStyle().setBigContentTitle(summary.headline)
        summary.lines().forEach { style.addLine(it) }
        if (stale > 0) {
            style.addLine("$stale task${if (stale == 1) "" else "s"} untouched for 3 weeks - tidy up from the task list")
        }
        if (ruleIdeas > 0) {
            style.addLine("$ruleIdeas rule idea${if (ruleIdeas == 1) "" else "s"} from what you kept and dropped - Settings, How many tasks")
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_BRIEF)
            .setSmallIcon(R.drawable.ic_stat_taskmind)
            .setColor(context.getColor(WidgetLook.accent(context)))
            .setContentTitle("Your week")
            .setContentText(summary.headline)
            .setStyle(style)
            .setContentIntent(contentIntent(ROUTE_TASKS))
            .setAutoCancel(true)
            .build()
        postSafely(ID_WEEKLY, notification)
    }

    /** One button on a task notification, routed to [TaskActionReceiver]. */
    private fun taskAction(action: String, taskId: String, notificationId: Int, label: String): NotificationCompat.Action {
        val intent = Intent(context, TaskActionReceiver::class.java)
            .setAction(action)
            .putExtra(TaskActionReceiver.EXTRA_TASK_ID, taskId)
            .putExtra(TaskActionReceiver.EXTRA_NOTIFICATION_ID, notificationId)
        // Distinct per task and per button, or Android hands back one shared
        // PendingIntent and every button does whatever was registered last.
        val pending = PendingIntent.getBroadcast(
            context,
            ("$action:$taskId").hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Action(R.drawable.ic_stat_taskmind, label, pending)
    }

    fun postMandatoryUpdate(versionName: String) {
        if (!canPost()) return
        val notification = NotificationCompat.Builder(context, CHANNEL_UPDATES)
            .setSmallIcon(R.drawable.ic_stat_taskmind)
            .setColor(context.getColor(WidgetLook.accent(context)))
            .setContentTitle("TaskMind $versionName is required")
            .setContentText("Tap to install the update.")
            .setContentIntent(contentIntent(ROUTE_STATUS))
            .setAutoCancel(true)
            .build()
        postSafely(ID_UPDATE, notification)
    }

    /**
     * The foreground-service notification. Deferred so short runs never draw at
     * all, on a minimum-importance channel so they never make a sound.
     */
    fun foregroundNotification(text: String): Notification =
        NotificationCompat.Builder(context, CHANNEL_SERVICE)
            .setSmallIcon(R.drawable.ic_stat_taskmind)
            .setColor(context.getColor(WidgetLook.accent(context)))
            .setContentTitle("TaskMind")
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setSilent(true)
            .setOngoing(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_DEFERRED)
            .setContentIntent(contentIntent(ROUTE_STATUS))
            .build()

    private fun postSafely(id: Int, notification: Notification) {
        runCatching { manager.notify(id, notification) }
    }

    companion object {
        const val CHANNEL_TASKS = "tasks"
        const val CHANNEL_PRIORITY = "priority_tasks"
        const val CHANNEL_REVIEW = "review"
        const val CHANNEL_REMINDERS = "reminders"
        const val CHANNEL_SERVICE = "service"
        const val CHANNEL_UPDATES = "updates"
        const val CHANNEL_BRIEF = "brief"
        const val CHANNEL_FOLLOWUPS = "followups"
        const val CHANNEL_CALLER = "caller"

        /** Captured tasks bundle under one summary once there are two (v1.39). */
        const val GROUP_CAPTURED = "taskmind.captured"

        const val ID_TASK_SUMMARY = 1001
        const val ID_REVIEW_SUMMARY = 1003
        const val ID_TEST = 1004
        const val ID_BRIEF_MORNING = 1005
        const val ID_BRIEF_EVENING = 1006
        const val ID_WEEKLY = 1007
        const val ID_MEETING_PREP = 1008
        const val ID_MEETING_AFTER = 1009
        const val ID_CHASE = 1010
        const val ID_CALL_AFTER = 1011
        const val ID_CALL_BRIEF = 1012
        const val ID_UPDATE = 1002
        const val ID_FOREGROUND_WORKER = 1101
        const val ID_FOREGROUND_RESIDENCY = 1102

        const val ROUTE_TASKS = "tasks"
        const val ROUTE_STATUS = "status"
        const val ROUTE_REVIEW = "review"
        const val ROUTE_MISSED = "missed"
        const val ROUTE_TASK_DETAIL = "task"

        /** The task sound plays at most once in this long; the notifications themselves are never held back. */
        private const val TASK_ALERT_GAP_MILLIS = 60 * 1000L
        private const val TASK_ID_BASE = 100_000
        private const val TASK_ID_RANGE = 900_000
        private const val MUTE_OFFER_TIMEOUT_MILLIS = 2 * 60 * 1000L
    }
}
