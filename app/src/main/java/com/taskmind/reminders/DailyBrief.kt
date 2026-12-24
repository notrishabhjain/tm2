package com.taskmind.reminders

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.taskmind.core.Brief
import com.taskmind.core.Cleanup
import com.taskmind.core.DateResolver
import com.taskmind.core.FocusLog
import com.taskmind.core.Rules
import com.taskmind.data.repo.TaskRanking
import com.taskmind.diagnostics.CaptureHealth
import com.taskmind.core.LogLevel
import com.taskmind.core.Stage
import com.taskmind.core.TaskStatus
import com.taskmind.core.WaitingOn
import com.taskmind.core.WeeklyReview
import com.taskmind.data.db.entity.TaskEntity
import com.taskmind.tagging.AutoTagger
import com.taskmind.di.AppContainer
import com.taskmind.prefs.UiPreferences
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The morning brief and the evening wrap-up.
 *
 * Two alarms a day, each re-armed when it fires and whenever the app starts.
 * They are window alarms, not exact ones: a brief that arrives at 9:04 is
 * fine, and exact alarms need a permission this should not have to ask for.
 *
 * What each says is decided by [Brief], which is pure and tested; this file
 * is only the clock and the notification.
 */
object DailyBrief {

    const val MORNING_HOUR = 9
    /** 18:30: the wrap-up and the digest of maybes, in one notification. */
    const val EVENING_HOUR = 18
    const val EVENING_MINUTE = 30

    private const val WINDOW_MILLIS = 10 * 60 * 1000L

    /** Arms (or disarms) both alarms to match the current preferences. */
    suspend fun schedule(context: Context) {
        val app = context.applicationContext
        val prefs = UiPreferences(app).current()
        arm(app, Brief.Kind.MORNING, prefs.morningBrief)
        arm(app, Brief.Kind.EVENING, prefs.eveningBrief)
        armWeekly(app, prefs.weeklyReview)
        armChase(app, AppContainer.get(app).twinStore.current().chaseNotifications)
        runCatching { MeetingNudges.schedule(app) }
    }

    /** Late morning, once a day: the people whose promises have aged. */
    private fun armChase(context: Context, enabled: Boolean) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val pending = PendingIntent.getBroadcast(
            context,
            REQUEST_CHASE,
            Intent(context, BriefReceiver::class.java)
                .setAction(BriefReceiver.ACTION)
                .putExtra(BriefReceiver.EXTRA_KIND, BriefReceiver.KIND_CHASE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        if (!enabled) {
            runCatching { alarms.cancel(pending) }
            return
        }
        val at = Brief.nextAt(CHASE_HOUR, System.currentTimeMillis(), CHASE_MINUTE)
        runCatching { alarms.setWindow(AlarmManager.RTC_WAKEUP, at, WINDOW_MILLIS, pending) }
    }

    /** Posts the chase notification now, if anyone's promise has aged. */
    suspend fun postChase(context: Context) {
        val container = AppContainer.get(context)
        val chase = container.twinBrain.overview().chase
        val first = chase.firstOrNull() ?: return
        val now = System.currentTimeMillis()
        val lines = chase.take(4).map { c ->
            val since = if (c.overdue(now)) "was due " + com.taskmind.core.Nudge.ago(c.dueAt ?: c.since, now) else "promised " + com.taskmind.core.Nudge.ago(c.since, now)
            "${c.person}: ${c.title} - $since"
        }
        container.notifier.postChase(lines, first.taskId, first.person)
    }

    private fun armWeekly(context: Context, enabled: Boolean) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val pending = PendingIntent.getBroadcast(
            context,
            REQUEST_WEEKLY,
            Intent(context, BriefReceiver::class.java)
                .setAction(BriefReceiver.ACTION)
                .putExtra(BriefReceiver.EXTRA_KIND, BriefReceiver.KIND_WEEKLY),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        if (!enabled) {
            runCatching { alarms.cancel(pending) }
            return
        }
        val at = WeeklyReview.nextSunday(WEEKLY_HOUR, System.currentTimeMillis())
        runCatching { alarms.setWindow(AlarmManager.RTC_WAKEUP, at, WINDOW_MILLIS, pending) }
    }

    /** Composes and posts the Sunday review now, if the week had anything in it. */
    suspend fun postWeekly(context: Context) {
        val container = AppContainer.get(context)
        val now = System.currentTimeMillis()
        val summary = WeeklyReview.summarise(weeklyItems(container), now) ?: return
        val ideas = runCatching { container.learningStore.ideas(now).size }.getOrDefault(0)
        val stale = runCatching {
            val open = TaskRanking.rankable(container.taskRepository.observeTasks().first())
            Cleanup.stale(open.map(TaskRanking::input), now).size
        }.getOrDefault(0)
        container.notifier.postWeekly(summary, ideas, stale)
    }

    /** The task list as the weekly review reads it. Also used by the Done view. */
    suspend fun weeklyItems(container: AppContainer): List<WeeklyReview.Item> =
        container.taskRepository.observeTasks().first()
            .filter { it.parentTaskId == null && it.status != TaskStatus.DELETED }
            .map { it.toWeeklyItem() }

    private fun arm(context: Context, kind: Brief.Kind, enabled: Boolean) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val pending = pendingIntent(context, kind)
        if (!enabled) {
            runCatching { alarms.cancel(pending) }
            return
        }
        val at = if (kind == Brief.Kind.MORNING) {
            Brief.nextAt(MORNING_HOUR, System.currentTimeMillis())
        } else {
            Brief.nextAt(EVENING_HOUR, System.currentTimeMillis(), EVENING_MINUTE)
        }
        runCatching { alarms.setWindow(AlarmManager.RTC_WAKEUP, at, WINDOW_MILLIS, pending) }
    }

    private fun pendingIntent(context: Context, kind: Brief.Kind): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            if (kind == Brief.Kind.MORNING) REQUEST_MORNING else REQUEST_EVENING,
            Intent(context, BriefReceiver::class.java)
                .setAction(BriefReceiver.ACTION)
                .putExtra(BriefReceiver.EXTRA_KIND, kind.name),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    /** Composes and posts one brief now, if there is anything to say. */
    suspend fun post(context: Context, kind: Brief.Kind) {
        val container = AppContainer.get(context)
        val now = System.currentTimeMillis()
        val all = container.taskRepository.observeTasks().first()
        val todayKey = DateResolver.dayKey(now)
        val items = all
            .filter { it.status == TaskStatus.ACTIVE && it.parentTaskId == null && !it.inbox }
            .map { Brief.Item(it.title, it.dueAt, WaitingOn.matches(it.title, it.tags), plannedToday = it.plannedFor == todayKey) }
        // The morning leads with the day's top things, and writes down which
        // they were so Health can say later whether they got done.
        val picks = if (kind == Brief.Kind.MORNING) {
            TaskRanking.focus(
                all,
                container.settingsRepository.current().aboutMe,
                now,
                Brief.PICKS,
                Rules.keyPeople(container.learningStore.rules.value),
            )
        } else {
            emptyList()
        }
        if (picks.isNotEmpty()) {
            CaptureHealth.recordFocus(context, FocusLog.Day(DateResolver.startOfDay(now), picks.map { it.first.id }))
        }
        val meetings = if (kind == Brief.Kind.MORNING && UiPreferences(context).current().calendarInBrief) {
            CalendarToday.read(context, now)
        } else {
            emptyList()
        }
        val maybes = if (kind == Brief.Kind.EVENING) {
            container.taskRepository.observePendingReviewCount().first()
        } else {
            0
        }
        val missed = if (kind == Brief.Kind.EVENING) {
            runCatching { container.missedMessages.find().size }.getOrDefault(0)
        } else {
            0
        }
        val inbox = all.count { it.inbox && it.status == TaskStatus.ACTIVE }
        val message = Brief.compose(
            kind, items, now, meetings, maybes, picks.map { (t, why) -> Brief.Pick(t.title, why) },
            inbox = if (kind == Brief.Kind.MORNING) inbox else 0,
            missed = missed,
        )
        if (message == null) {
            container.logger.write(Stage.SYSTEM, LogLevel.DEBUG, "${kind.name.lowercase()} brief: nothing to say")
            return
        }
        container.notifier.postBrief(kind, message)
    }

    private const val REQUEST_MORNING = 7101
    private const val REQUEST_EVENING = 7102
    private const val REQUEST_WEEKLY = 7103
    private const val REQUEST_CHASE = 7104

    const val CHASE_HOUR = 11
    const val CHASE_MINUTE = 30

    const val WEEKLY_HOUR = 18
}

/** One task as the weekly review sees it. */
fun TaskEntity.toWeeklyItem(): WeeklyReview.Item {
    val parsed = AutoTagger.parseLabel(sourceType, sourceLabel)
    return WeeklyReview.Item(
        title = title,
        open = status == TaskStatus.ACTIVE,
        createdAt = createdAt,
        completedAt = completedAt,
        from = parsed.group ?: parsed.person,
    )
}

/** Fires a brief, then arms the next one. Not exported. */
class BriefReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val name = intent.getStringExtra(EXTRA_KIND) ?: return
        val kind = Brief.Kind.entries.firstOrNull { it.name == name }
        if (kind == null && name != KIND_WEEKLY && name != KIND_CHASE) return
        val app = context.applicationContext
        val container = AppContainer.get(app)
        val pending = goAsync()
        container.applicationScope.launch {
            try {
                val prefs = UiPreferences(app).current()
                when (kind) {
                    null -> if (name == KIND_CHASE) {
                        if (container.twinStore.current().chaseNotifications) DailyBrief.postChase(app)
                    } else if (prefs.weeklyReview) {
                        DailyBrief.postWeekly(app)
                    }
                    Brief.Kind.MORNING -> if (prefs.morningBrief) DailyBrief.post(app, kind)
                    Brief.Kind.EVENING -> if (prefs.eveningBrief) DailyBrief.post(app, kind)
                }
            } catch (t: Throwable) {
                container.logger.write(Stage.SYSTEM, LogLevel.ERROR, "brief failed", t.toString())
            } finally {
                runCatching { DailyBrief.schedule(app) }
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION = "com.taskmind.action.BRIEF"
        const val EXTRA_KIND = "com.taskmind.extra.BRIEF_KIND"
        const val KIND_WEEKLY = "WEEKLY"
        const val KIND_CHASE = "CHASE"
    }
}
