package com.steampulse.monitor.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.steampulse.monitor.MainActivity
import com.steampulse.monitor.R
import com.steampulse.monitor.data.model.AlertEvent
import com.steampulse.monitor.data.model.AlertType
import com.steampulse.monitor.data.model.MonitorState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object NotificationHelper {
    const val ONGOING_NOTIFICATION_ID = 1001

    const val CHANNEL_MONITOR_STATUS = "channel_monitor_status"
    private const val LEGACY_CHANNEL_SALES = "channel_sales"
    private const val LEGACY_CHANNEL_REFUNDS = "channel_refunds"
    private const val LEGACY_CHANNEL_CCU = "channel_ccu"
    const val CHANNEL_SALES = "channel_sales_v2"
    const val CHANNEL_REFUNDS = "channel_refunds_v2"
    const val CHANNEL_REVIEWS = "channel_reviews"
    const val CHANNEL_CCU = "channel_ccu_v2"
    const val CHANNEL_WISHLIST = "channel_wishlist_v1"
    const val CHANNEL_DISCUSSIONS = "channel_discussions_v1"
    const val CHANNEL_MILESTONES = "channel_milestones_v1"
    const val CHANNEL_DIGEST = "channel_digest_v1"
    const val CHANNEL_SYSTEM = "channel_system"

    fun createChannels(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.deleteNotificationChannel(LEGACY_CHANNEL_SALES)
        manager.deleteNotificationChannel(LEGACY_CHANNEL_REFUNDS)
        manager.deleteNotificationChannel(LEGACY_CHANNEL_CCU)

        val defaultSoundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val audioAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val channels = listOf(
            NotificationChannel(
                CHANNEL_MONITOR_STATUS,
                "后台常驻监控状态",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "常驻显示今日销量、退款和同时在线人数简报"
                setShowBadge(false)
            },
            NotificationChannel(
                CHANNEL_SALES,
                "销量新增提醒",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "检测到 Steamworks 今日销量增加时使用系统默认声音提醒"
                setSound(defaultSoundUri, audioAttrs)
                enableVibration(true)
            },
            NotificationChannel(
                CHANNEL_REFUNDS,
                "退款提醒",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "检测到今日退款数量增加时提醒"
                setSound(defaultSoundUri, audioAttrs)
                enableVibration(true)
            },
            NotificationChannel(
                CHANNEL_REVIEWS,
                "新玩家评测提醒",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "收到新的玩家好评或差评时立即通知"
                setSound(defaultSoundUri, audioAttrs)
                enableVibration(true)
            },
            NotificationChannel(
                CHANNEL_CCU,
                "同时在线人数提醒",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "同时在线人数突破新高或突增时通知"
                setSound(defaultSoundUri, audioAttrs)
                enableVibration(true)
            },
            NotificationChannel(
                CHANNEL_WISHLIST,
                "愿望单新增提醒",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "愿望单数量新增时提醒"
                setSound(defaultSoundUri, audioAttrs)
            },
            NotificationChannel(
                CHANNEL_DISCUSSIONS,
                "社区讨论区新帖/回复提醒",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "社区讨论区收到玩家新帖或新回复时立即通知"
                setSound(defaultSoundUri, audioAttrs)
                enableVibration(true)
            },
            NotificationChannel(
                CHANNEL_MILESTONES,
                "销量与评价里程碑提醒",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "达成销量、回本收入或评测数量目标时发送庆祝提醒"
                setSound(defaultSoundUri, audioAttrs)
                enableVibration(true)
            },
            NotificationChannel(
                CHANNEL_DIGEST,
                "每日定时战报汇总",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "每天定时推送游戏昨日/今日战报汇总"
                setSound(defaultSoundUri, audioAttrs)
                enableVibration(true)
            },
            NotificationChannel(
                CHANNEL_SYSTEM,
                "系统与登录态提醒",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Steamworks Cookie 过期等需要处理的提醒"
                setSound(defaultSoundUri, audioAttrs)
                enableVibration(true)
            }
        )

        manager.createNotificationChannels(channels)
    }

    fun buildOngoingNotification(context: Context, state: MonitorState): Notification {
        val game = state.config.gameName.ifBlank {
            if (state.config.appId > 0) "App ${state.config.appId}" else "未设置游戏"
        }

        val salesPart = state.latestPortalSales?.let {
            "今日销量 ${it.grossUnits} 份 (\$${String.format(Locale.US, "%.2f", it.grossRevenueUsd)}) · 退款 ${it.returnedUnits}"
        } ?: "今日销量待同步"

        val ccuPart = state.latestCcu?.let { "在线 ${it.currentPlayers} 人" } ?: "在线待同步"

        val latestSync = maxOf(state.lastPortalSyncMillis, state.lastPublicSyncMillis)
        val timePart = if (latestSync > 0L) {
            SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(latestSync)) + " 更新"
        } else {
            "等待首次同步"
        }

        val nextCandidates = listOf(state.nextPublicSyncMillis, state.nextPortalSyncMillis).filter { it > 0L }
        val nextPart = nextCandidates.minOrNull()?.let { nextMs ->
            " · 下次 " + SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(nextMs))
        } ?: ""

        val summary = "$salesPart · $ccuPart · $timePart$nextPart"

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPending = PendingIntent.getActivity(
            context,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val pollNowIntent = Intent(context, SteamMonitorService::class.java).apply {
            action = SteamMonitorService.ACTION_POLL_NOW
        }
        val pollNowPending = PendingIntent.getService(
            context,
            1,
            pollNowIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(context, CHANNEL_MONITOR_STATUS)
            .setSmallIcon(R.mipmap.ic_launcher_round)
            .setContentTitle("SteamPulse · $game")
            .setContentText(summary)
            .setStyle(NotificationCompat.BigTextStyle().bigText(summary))
            .setContentIntent(contentPending)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, "立即刷新", pollNowPending)
            .build()
    }

    fun postAlertNotification(context: Context, event: AlertEvent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val channelId = when (event.type) {
            AlertType.SALE -> CHANNEL_SALES
            AlertType.REFUND -> CHANNEL_REFUNDS
            AlertType.REVIEW_POSITIVE, AlertType.REVIEW_NEGATIVE -> CHANNEL_REVIEWS
            AlertType.CCU_PEAK, AlertType.CCU_SPIKE -> CHANNEL_CCU
            AlertType.WISHLIST -> CHANNEL_WISHLIST
            AlertType.DISCUSSION -> CHANNEL_DISCUSSIONS
            AlertType.MILESTONE -> CHANNEL_MILESTONES
            AlertType.DAILY_DIGEST -> CHANNEL_DIGEST
            AlertType.SESSION_EXPIRED, AlertType.ERROR -> CHANNEL_SYSTEM
        }

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPending = PendingIntent.getActivity(
            context,
            event.id.hashCode(),
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.mipmap.ic_launcher_round)
            .setContentTitle(event.title)
            .setContentText(event.message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(event.message))
            .setContentIntent(contentPending)
            .setAutoCancel(true)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()

        NotificationManagerCompat.from(context).notify(event.id.hashCode(), notification)
    }

    fun sendTestSaleNotification(context: Context, gameName: String) {
        val label = gameName.ifBlank { "SteamPulse 测试游戏" }
        postAlertNotification(
            context,
            AlertEvent(
                id = "test_sale_${System.currentTimeMillis()}",
                type = AlertType.SALE,
                title = "🎉 $label 新卖出 +1 份！（测试通知）",
                message = "今日累计 42 份 (+\$14.99，今日总计 \$629.58)",
                timestampMillis = System.currentTimeMillis()
            )
        )
    }
}
