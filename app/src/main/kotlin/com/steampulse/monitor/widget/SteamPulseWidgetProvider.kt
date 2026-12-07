package com.steampulse.monitor.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.widget.RemoteViews
import com.steampulse.monitor.MainActivity
import com.steampulse.monitor.R
import com.steampulse.monitor.SteamPulseApp
import com.steampulse.monitor.data.storage.StateRepository
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class SteamPulseWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (appWidgetId in appWidgetIds) {
            updateSingleWidget(context, appWidgetManager, appWidgetId)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_WIDGET_REFRESH) {
            val app = context.applicationContext as? SteamPulseApp ?: return
            val pending = goAsync()
            val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            val lock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SteamPulse:WidgetRefresh")
            lock.setReferenceCounted(false)
            lock.acquire(35_000L)

            CoroutineScope(Dispatchers.IO).launch {
                try {
                    withTimeoutOrNull(30_000L) {
                        app.pollCoordinator.pollAll(
                            trigger = "小组件",
                            includeFinancial = app.repository.state.value.hasFinancialApiKey
                        )
                    }
                    updateAllWidgets(context)
                } finally {
                    if (lock.isHeld) runCatching { lock.release() }
                    pending.finish()
                }
            }
        }
    }

    companion object {
        const val ACTION_WIDGET_REFRESH = "com.steampulse.monitor.action.WIDGET_REFRESH"

        fun updateAllWidgets(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, SteamPulseWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            for (id in ids) {
                updateSingleWidget(context, manager, id)
            }
        }

        private fun updateSingleWidget(
            context: Context,
            manager: AppWidgetManager,
            appWidgetId: Int
        ) {
            val app = context.applicationContext as? SteamPulseApp
            val state = (app?.repository ?: StateRepository(context)).state.value
            val telemetry = state.activeTelemetry()
            val cfg = state.config

            val views = RemoteViews(context.packageName, R.layout.widget_steampulse)
            val gameName = cfg.gameName.ifBlank {
                if (cfg.appId > 0L) "App ${cfg.appId}" else "未设置游戏"
            }
            views.setTextViewText(R.id.widget_title, "SteamPulse · $gameName")

            val latestSync = maxOf(
                telemetry.lastPortalSyncMillis,
                telemetry.lastPublicSyncMillis,
                telemetry.financialLastSyncMillis
            )
            val updatedText = if (latestSync > 0L) {
                SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(latestSync))
            } else {
                "待同步"
            }
            views.setTextViewText(R.id.widget_updated, updatedText)

            val portal = telemetry.portalSales
            if (portal != null) {
                views.setTextViewText(R.id.widget_today_sales, "${portal.grossUnits} 份")
                views.setTextViewText(
                    R.id.widget_today_sub,
                    "\$${String.format(Locale.US, "%.2f", portal.grossRevenueUsd)} · 退${portal.returnedUnits}"
                )
            } else {
                views.setTextViewText(R.id.widget_today_sales, "--")
                views.setTextViewText(R.id.widget_today_sub, "等待同步")
            }

            val totalNetUsd = telemetry.dailyHistory.sumOf { it.netRevenueUsd }
            val estTakeUsd = totalNetUsd * (1.0 - cfg.steamCutPercent / 100.0)
            val estTakeCny = estTakeUsd * cfg.usdToCnyRate
            if (telemetry.dailyHistory.isNotEmpty()) {
                views.setTextViewText(
                    R.id.widget_revenue_main,
                    "¥${String.format(Locale.US, "%.0f", estTakeCny)}"
                )
                val lifeStr = telemetry.lifetimeGrossUsd?.let { " · 生涯\$${it.toInt()}" } ?: ""
                views.setTextViewText(
                    R.id.widget_revenue_sub,
                    "\$${String.format(Locale.US, "%.2f", estTakeUsd)}$lifeStr"
                )
            } else if (telemetry.lifetimeGrossUsd != null) {
                views.setTextViewText(
                    R.id.widget_revenue_main,
                    "\$${String.format(Locale.US, "%.0f", telemetry.lifetimeGrossUsd)}"
                )
                views.setTextViewText(R.id.widget_revenue_sub, "生涯毛收入")
            } else {
                views.setTextViewText(R.id.widget_revenue_main, "--")
                views.setTextViewText(R.id.widget_revenue_sub, "需财务Key")
            }

            val ccu = telemetry.ccu
            val ccuStr = if (ccu != null) "在线: ${ccu.currentPlayers} (峰${ccu.peakPlayers})" else "在线: --"
            views.setTextViewText(R.id.widget_ccu, ccuStr)

            val wl7 = telemetry.wishlistHistory.take(7)
            val wlStr = if (wl7.isNotEmpty()) {
                val adds = wl7.sumOf { it.adds }
                val buys = wl7.sumOf { it.purchases }
                "7日愿望单: +$adds (买$buys)"
            } else {
                "7日愿望单: --"
            }
            views.setTextViewText(R.id.widget_wishlist, wlStr)

            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openPending = PendingIntent.getActivity(
                context,
                3001,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, openPending)

            val refreshIntent = Intent(context, SteamPulseWidgetProvider::class.java).apply {
                action = ACTION_WIDGET_REFRESH
            }
            val refreshPending = PendingIntent.getBroadcast(
                context,
                3002,
                refreshIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_refresh_btn, refreshPending)

            manager.updateAppWidget(appWidgetId, views)
        }
    }
}
