package com.steampulse.monitor.service

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.steampulse.monitor.SteamPulseApp
import com.steampulse.monitor.data.storage.StateRepository
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class SteamMonitorService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var notificationObserverJob: Job? = null
    private var watchdogJob: Job? = null

    private val app: SteamPulseApp
        get() = application as SteamPulseApp

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        _isRunning.value = true
        NotificationHelper.createChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        _isRunning.value = true
        when (intent?.action) {
            ACTION_STOP -> {
                app.repository.setMonitoringEnabled(false)
                cancelAllAlarmsFromContext(this)
                SteamSyncWorker.cancel(this)
                app.repository.updateState {
                    it.copy(nextPublicSyncMillis = 0L, nextPortalSyncMillis = 0L)
                }
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_POLL_NOW -> {
                ensureForegroundStarted()
                app.repository.setMonitoringEnabled(true)
                ensureObserversRunning()
                scheduleBothAlarms()
                SteamSyncWorker.schedule(this)
                serviceScope.launch {
                    withPollWakeLock {
                        app.pollCoordinator.pollAll(
                            trigger = "手动",
                            includeFinancial = app.repository.state.value.hasFinancialApiKey
                        )
                    }
                }
                return START_STICKY
            }

            ACTION_POLL_PUBLIC -> {
                ensureForegroundStarted()
                ensureObserversRunning()
                schedulePublicAlarm()
                serviceScope.launch {
                    withPollWakeLock {
                        app.pollCoordinator.pollPublicMetrics(trigger = "Alarm(FGS)")
                    }
                }
                return START_STICKY
            }

            ACTION_POLL_PORTAL -> {
                ensureForegroundStarted()
                ensureObserversRunning()
                schedulePortalAlarm()
                serviceScope.launch {
                    withPollWakeLock {
                        app.pollCoordinator.pollPortalSales(trigger = "Alarm(FGS)")
                        if (app.repository.state.value.hasFinancialApiKey) {
                            app.pollCoordinator.pollFinancialAndWishlists(trigger = "Alarm(FGS)", forceFull = false)
                        }
                    }
                }
                return START_STICKY
            }

            ACTION_SYNC_FINANCIAL -> {
                ensureForegroundStarted()
                ensureObserversRunning()
                serviceScope.launch {
                    withPollWakeLock {
                        app.pollCoordinator.pollFinancialAndWishlists(trigger = "财务同步", forceFull = false)
                    }
                }
                return START_STICKY
            }

            ACTION_RESCHEDULE -> {
                ensureForegroundStarted()
                ensureObserversRunning()
                scheduleBothAlarms()
                SteamSyncWorker.schedule(this)
                return START_STICKY
            }

            else -> {
                ensureForegroundStarted()
                app.repository.setMonitoringEnabled(true)
                ensureObserversRunning()
                scheduleBothAlarms()
                SteamSyncWorker.schedule(this)
                serviceScope.launch {
                    withPollWakeLock {
                        app.pollCoordinator.pollAll(
                            trigger = "启动",
                            includeFinancial = app.repository.state.value.hasFinancialApiKey
                        )
                    }
                }
                return START_STICKY
            }
        }
    }

    private fun ensureForegroundStarted() {
        val notification = NotificationHelper.buildOngoingNotification(
            context = this,
            state = app.repository.state.value
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceCompat.startForeground(
                this,
                NotificationHelper.ONGOING_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NotificationHelper.ONGOING_NOTIFICATION_ID, notification)
        }
    }

    private fun ensureObserversRunning() {
        if (notificationObserverJob == null) {
            notificationObserverJob = serviceScope.launch {
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                app.repository.state.collect { state ->
                    if (state.monitoringEnabled) {
                        val updated = NotificationHelper.buildOngoingNotification(this@SteamMonitorService, state)
                        nm.notify(NotificationHelper.ONGOING_NOTIFICATION_ID, updated)
                    }
                }
            }
        }

        if (watchdogJob == null) {
            watchdogJob = serviceScope.launch {
                while (isActive) {
                    delay(60_000L)
                    val state = app.repository.state.value
                    if (!state.monitoringEnabled || state.config.effectiveGames().isEmpty()) continue
                    val now = System.currentTimeMillis()

                    if (state.nextPublicSyncMillis > 0L && now >= state.nextPublicSyncMillis + 15_000L) {
                        schedulePublicAlarm()
                        withPollWakeLock {
                            app.pollCoordinator.pollPublicMetrics(trigger = "Watchdog")
                        }
                    }

                    if (state.nextPortalSyncMillis > 0L && now >= state.nextPortalSyncMillis + 15_000L) {
                        schedulePortalAlarm()
                        withPollWakeLock {
                            app.pollCoordinator.pollPortalSales(trigger = "Watchdog")
                            if (app.repository.state.value.hasFinancialApiKey) {
                                app.pollCoordinator.pollFinancialAndWishlists(trigger = "Watchdog", forceFull = false)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun scheduleBothAlarms() {
        schedulePublicAlarm()
        schedulePortalAlarm()
        scheduleDailyDigestAlarmFromContext(this)
    }

    private fun schedulePublicAlarm() {
        val nextAt = scheduleAlarmFromContext(this, isPublic = true)
        app.repository.updateState { it.copy(nextPublicSyncMillis = nextAt) }
    }

    private fun schedulePortalAlarm() {
        val nextAt = scheduleAlarmFromContext(this, isPublic = false)
        app.repository.updateState { it.copy(nextPortalSyncMillis = nextAt) }
    }

    private suspend fun withPollWakeLock(block: suspend () -> Unit) {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        val lock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SteamPulse:PollLock")
        lock.setReferenceCounted(false)
        lock.acquire(45_000L)
        try {
            block()
        } finally {
            if (lock.isHeld) {
                runCatching { lock.release() }
            }
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        super.onTimeout(startId, fgsType)
        stopSelf()
    }

    override fun onDestroy() {
        _isRunning.value = false
        notificationObserverJob?.cancel()
        notificationObserverJob = null
        watchdogJob?.cancel()
        watchdogJob = null
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.steampulse.monitor.action.START"
        const val ACTION_STOP = "com.steampulse.monitor.action.STOP"
        const val ACTION_POLL_NOW = "com.steampulse.monitor.action.POLL_NOW"
        const val ACTION_POLL_PUBLIC = "com.steampulse.monitor.action.POLL_PUBLIC"
        const val ACTION_POLL_PORTAL = "com.steampulse.monitor.action.POLL_PORTAL"
        const val ACTION_RESCHEDULE = "com.steampulse.monitor.action.RESCHEDULE"
        const val ACTION_SYNC_FINANCIAL = "com.steampulse.monitor.action.SYNC_FINANCIAL"

        private const val REQ_PUBLIC = 2001
        private const val REQ_PORTAL = 2002
        private const val REQ_DAILY_DIGEST = 2003

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun scheduleDailyDigestAlarmFromContext(context: Context) {
            val app = context.applicationContext as? SteamPulseApp
            val state = (app?.repository ?: StateRepository(context)).state.value
            val cfg = state.config
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val pending = buildDailyDigestPendingIntent(context)
            alarmManager.cancel(pending)

            if (!state.monitoringEnabled || !cfg.dailyDigestEnabled || cfg.effectiveGames().isEmpty()) {
                return
            }

            val now = ZonedDateTime.now()
            val todayStr = LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE)
            val targetTime = LocalTime.of(cfg.dailyDigestHour.coerceIn(0, 23), cfg.dailyDigestMinute.coerceIn(0, 59))
            var nextTrigger = now.toLocalDate().atTime(targetTime).atZone(now.zone)
            if (!nextTrigger.isAfter(now) || state.lastDailyDigestDate == todayStr) {
                nextTrigger = nextTrigger.plusDays(1)
            }

            val triggerMillis = nextTrigger.toInstant().toEpochMilli()
            val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                alarmManager.canScheduleExactAlarms()
            } else {
                true
            }
            if (canExact) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pending)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pending)
            }
        }

        private fun buildDailyDigestPendingIntent(context: Context): PendingIntent {
            val intent = Intent(context, PollAlarmReceiver::class.java).apply {
                action = PollAlarmReceiver.ACTION_ALARM_DAILY_DIGEST
            }
            return PendingIntent.getBroadcast(
                context,
                REQ_DAILY_DIGEST,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        fun scheduleAlarmFromContext(context: Context, isPublic: Boolean): Long {
            val app = context.applicationContext as? SteamPulseApp
            val cfg = (app?.repository ?: StateRepository(context)).state.value.config
            val delayMinutes = if (isPublic) {
                cfg.publicPollMinutes.coerceIn(1, 60)
            } else {
                cfg.portalPollMinutes.coerceIn(10, 120)
            }
            val delayMs = delayMinutes * 60_000L
            val triggerElapsed = SystemClock.elapsedRealtime() + delayMs
            val nextWallMillis = System.currentTimeMillis() + delayMs

            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val pending = buildAlarmPendingIntent(context, isPublic)
            alarmManager.cancel(pending)

            val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                alarmManager.canScheduleExactAlarms()
            } else {
                true
            }

            if (canExact) {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    triggerElapsed,
                    pending
                )
            } else {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    triggerElapsed,
                    pending
                )
            }
            return nextWallMillis
        }

        fun cancelAllAlarmsFromContext(context: Context) {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            alarmManager.cancel(buildAlarmPendingIntent(context, isPublic = true))
            alarmManager.cancel(buildAlarmPendingIntent(context, isPublic = false))
            alarmManager.cancel(buildDailyDigestPendingIntent(context))
        }

        private fun buildAlarmPendingIntent(context: Context, isPublic: Boolean): PendingIntent {
            val intent = Intent(context, PollAlarmReceiver::class.java).apply {
                action = if (isPublic) {
                    PollAlarmReceiver.ACTION_ALARM_PUBLIC
                } else {
                    PollAlarmReceiver.ACTION_ALARM_PORTAL
                }
            }
            return PendingIntent.getBroadcast(
                context,
                if (isPublic) REQ_PUBLIC else REQ_PORTAL,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        fun start(context: Context) {
            val intent = Intent(context, SteamMonitorService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, SteamMonitorService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.startService(intent) }
        }

        fun pollNow(context: Context) {
            val intent = Intent(context, SteamMonitorService::class.java).apply {
                action = ACTION_POLL_NOW
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun reschedule(context: Context) {
            val intent = Intent(context, SteamMonitorService::class.java).apply {
                action = ACTION_RESCHEDULE
            }
            ContextCompat.startForegroundService(context, intent)
        }
    }
}
