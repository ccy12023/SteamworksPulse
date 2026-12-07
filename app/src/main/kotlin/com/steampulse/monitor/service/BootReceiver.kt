package com.steampulse.monitor.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.steampulse.monitor.data.storage.StateRepository

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            val repo = StateRepository(context)
            val state = repo.state.value
            if (state.monitoringEnabled && state.config.autoStartOnBoot && state.config.effectiveGames().isNotEmpty()) {
                SteamSyncWorker.schedule(context)
                SteamMonitorService.scheduleAlarmFromContext(context, isPublic = true)
                SteamMonitorService.scheduleAlarmFromContext(context, isPublic = false)
                SteamMonitorService.scheduleDailyDigestAlarmFromContext(context)
                runCatching { SteamMonitorService.start(context) }
            }
        }
    }
}
