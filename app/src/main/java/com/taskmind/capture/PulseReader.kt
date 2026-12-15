package com.taskmind.capture

import com.taskmind.core.CapturePulse
import com.taskmind.core.CaptureState
import com.taskmind.di.AppContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Reads what [CapturePulse] needs from the phone (v1.37.1, shared in v1.41 by
 * Today and the "Not yet tasks" screen, so both say the same thing).
 */
object PulseReader {

    suspend fun read(container: AppContainer): CapturePulse.Problem? = withContext(Dispatchers.IO) {
        val s = container.settingsRepository.current()
        val raw = container.database.rawCaptureDao()
        val now = System.currentTimeMillis()
        CapturePulse.assess(
            CapturePulse.Input(
                now = now,
                notificationAccess = NotificationCaptureService.isEnabled(container.context),
                cloudConsent = s.cloudConsent,
                captureNotifications = s.captureNotifications,
                hasKey = container.secretStore.hasLlmKey(),
                whatsAppLastSeen = container.database.seenPackageDao().lastSeen(listOf("com.whatsapp", "com.whatsapp.w4b")),
                pending = raw.countByState(CaptureState.PENDING_EXTRACTION),
                oldestPendingAt = raw.oldestCapturedAt(CaptureState.PENDING_EXTRACTION),
                blocked = raw.countByState(CaptureState.BLOCKED_CONFIG),
                cooldownUntil = container.runtimeStateStore.current().llmCooldown.until,
            ),
        )
    }
}
