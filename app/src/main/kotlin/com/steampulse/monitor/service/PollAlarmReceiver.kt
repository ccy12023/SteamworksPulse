package com.steampulse.monitor.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import androidx.core.content.ContextCompat
import com.steampulse.monitor.SteamPulseApp
import com.steampulse.monitor.data.storage.StateRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class PollAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? SteamPulseApp
        val repo = app?.repository ?: StateRepository(context)
        val state = repo.state.value
        if (!state.monitoringEnabled || state.config.effectiveGames().isEmpty()) return

        if (intent.action == ACTION_ALARM_DAILY_DIGEST) {
            SteamMonitorService.scheduleDailyDigestAlarmFromContext(context)
            if (app != null) {
                val pending = goAsync()
                val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
                val lock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SteamPulse:DigestLock")
                lock.setReferenceCounted(false)
                lock.acquire(25_000L)
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        withTimeoutOrNull(20_000L) {
                            app.pollCoordinator.sendDailyDigestIfDue(trigger = "定时战报", force = false)
                        }
                    } finally {
                        if (lock.isHeld) runCatching { lock.release() }
                        pending.finish()
                    }
                }
            }
            return
        }

        val isPublic = when (intent.action) {
            ACTION_ALARM_PUBLIC -> true
            ACTION_ALARM_PORTAL -> false
            else -> return
        }

        val nextAt = SteamMonitorService.scheduleAlarmFromContext(context, isPublic = isPublic)
        repo.updateState { cur ->
            if (isPublic) cur.copy(nextPublicSyncMillis = nextAt)
            else cur.copy(nextPortalSyncMillis = nextAt)
        }

        val serviceIntent = Intent(context, SteamMonitorService::class.java).apply {
            action = if (isPublic) {
                SteamMonitorService.ACTION_POLL_PUBLIC
            } else {
                SteamMonitorService.ACTION_POLL_PORTAL
            }
        }

        val startedFgs = runCatching {
            ContextCompat.startForegroundService(context, serviceIntent)
        }.isSuccess

        if (!startedFgs && app != null) {
            val pending = goAsync()
            val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            val lock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SteamPulse:AlarmBgLock")
            lock.setReferenceCounted(false)
            lock.acquire(40_000L)

            CoroutineScope(Dispatchers.IO).launch {
                try {
                    withTimeoutOrNull(35_000L) {
                        if (isPublic) {
                            app.pollCoordinator.pollPublicMetrics(trigger = "Alarm(BG)")
                        } else {
                            app.pollCoordinator.pollPortalSales(trigger = "Alarm(BG)")
                            if (app.repository.state.value.hasFinancialApiKey) {
                                app.pollCoordinator.pollFinancialAndWishlists(trigger = "Alarm(BG)", forceFull = false)
                            }
                        }
                        app.pollCoordinator.sendDailyDigestIfDue(trigger = "Alarm(BG)", force = false)
                    }
                } finally {
                    if (lock.isHeld) {
                        runCatching { lock.release() }
                    }
                    pending.finish()
                }
            }
        }
    }

    companion object {
        const val ACTION_ALARM_PUBLIC = "com.steampulse.monitor.alarm.PUBLIC"
        const val ACTION_ALARM_PORTAL = "com.steampulse.monitor.alarm.PORTAL"
        const val ACTION_ALARM_DAILY_DIGEST = "com.steampulse.monitor.alarm.DAILY_DIGEST"
    }
}
