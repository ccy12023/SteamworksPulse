package com.steampulse.monitor.domain

import android.content.Context
import android.webkit.CookieManager
import com.steampulse.monitor.data.model.AlertEvent
import com.steampulse.monitor.data.model.AlertType
import com.steampulse.monitor.data.model.GameTelemetry
import com.steampulse.monitor.data.model.PortalSessionStatus
import com.steampulse.monitor.data.model.SyncLogEntry
import com.steampulse.monitor.data.network.PortalFetchResult
import com.steampulse.monitor.data.network.SteamFinancialApi
import com.steampulse.monitor.data.network.SteamPortalClient
import com.steampulse.monitor.data.network.SteamPortalParser
import com.steampulse.monitor.data.network.SteamPublicApi
import com.steampulse.monitor.data.storage.StateRepository
import com.steampulse.monitor.service.NotificationHelper
import com.steampulse.monitor.widget.SteamPulseWidgetProvider
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class PollCoordinator(
    private val context: Context,
    private val repository: StateRepository,
    private val publicApi: SteamPublicApi = SteamPublicApi(),
    private val portalClient: SteamPortalClient = SteamPortalClient(),
    private val financialApi: SteamFinancialApi = SteamFinancialApi()
) {
    private val mutex = Mutex()

    suspend fun pollAll(trigger: String = "手动", includeFinancial: Boolean = false) {
        pollPublicMetrics(trigger)
        pollPortalSales(trigger)
        if (includeFinancial && repository.state.value.hasFinancialApiKey) {
            pollFinancialAndWishlists(trigger = trigger, forceFull = false)
        }
        sendDailyDigestIfDue(trigger = trigger, force = false)
        SteamPulseWidgetProvider.updateAllWidgets(context)
    }

    suspend fun pollPublicMetrics(trigger: String = "自动") = mutex.withLock {
        val state = repository.state.value
        val games = state.config.effectiveGames()
        if (games.isEmpty()) return@withLock

        repository.setPollingNow(true)
        try {
            val now = System.currentTimeMillis()
            val generatedAlerts = mutableListOf<AlertEvent>()
            var anySuccess = false
            val summaryParts = mutableListOf<String>()

            for (game in games) {
                val label = game.gameName.ifBlank { "App ${game.appId}" }
                val telemetry = repository.state.value.gameTelemetry[game.appId] ?: GameTelemetry()
                val cfg = repository.state.value.config

                var updatedCcu = telemetry.ccu
                publicApi.fetchCurrentPlayers(game.appId).onSuccess { count ->
                    anySuccess = true
                    val (nextCcu, ccuAlerts) = DeltaDetector.evaluateCcu(
                        config = cfg,
                        prevCcu = telemetry.ccu,
                        newPlayers = count,
                        nowMillis = now,
                        gameLabel = label
                    )
                    updatedCcu = nextCcu
                    generatedAlerts += ccuAlerts
                    if (game.appId == cfg.appId) {
                        summaryParts += "CCU $count"
                    }
                }

                var updatedReviews = telemetry.reviews
                var updatedSeen = telemetry.seenReviewIds
                var updatedVerdicts = telemetry.seenReviewVerdicts
                var updatedTimestamps = telemetry.seenReviewUpdated
                var updatedReviewsSeeded = telemetry.reviewsBaselineSeeded
                publicApi.fetchRecentReviews(game.appId, now).onSuccess { summary ->
                    anySuccess = true
                    updatedReviews = summary
                    val eval = DeltaDetector.evaluateReviews(
                        config = cfg,
                        baselineSeeded = telemetry.reviewsBaselineSeeded,
                        seenIds = telemetry.seenReviewIds,
                        seenVerdicts = telemetry.seenReviewVerdicts,
                        seenUpdated = telemetry.seenReviewUpdated,
                        summary = summary,
                        nowMillis = now,
                        gameLabel = label
                    )
                    updatedReviewsSeeded = eval.baselineSeeded
                    updatedSeen = eval.seenIds
                    updatedVerdicts = eval.verdicts
                    updatedTimestamps = eval.updatedTimestamps
                    generatedAlerts += eval.alerts
                    if (game.appId == cfg.appId) {
                        summaryParts += "评测 ${summary.totalReviews}"
                    }
                }

                var updatedDiscussions = telemetry.discussions
                var updatedDiscSeeded = telemetry.discussionsBaselineSeeded
                var updatedDiscReplies = telemetry.seenDiscussionReplies
                publicApi.fetchDiscussions(game.appId).onSuccess { topics ->
                    anySuccess = true
                    updatedDiscussions = topics
                    val discEval = DeltaDetector.evaluateDiscussions(
                        config = cfg,
                        baselineSeeded = telemetry.discussionsBaselineSeeded,
                        seenReplies = telemetry.seenDiscussionReplies,
                        topics = topics,
                        nowMillis = now,
                        gameLabel = label
                    )
                    updatedDiscSeeded = discEval.baselineSeeded
                    updatedDiscReplies = discEval.seenReplies
                    generatedAlerts += discEval.alerts
                }

                var updatedPrice = telemetry.storePrice
                val needPriceRefresh = updatedPrice == null ||
                    now - updatedPrice.fetchedAtMillis >= PRICE_REFRESH_INTERVAL_MS
                if (needPriceRefresh) {
                    publicApi.fetchStorePrice(game.appId, now).onSuccess { price ->
                        if (price != null) {
                            anySuccess = true
                            updatedPrice = price
                        }
                    }
                }

                val totalNetUnits = telemetry.dailyHistory.sumOf { it.netUnits }
                val estTakeCny = telemetry.dailyHistory.sumOf { it.netRevenueUsd } *
                    (1.0 - cfg.steamCutPercent / 100.0) * cfg.usdToCnyRate
                val msEval = DeltaDetector.evaluateMilestones(
                    config = cfg,
                    gameLabel = label,
                    achieved = telemetry.achievedMilestones,
                    totalNetUnits = totalNetUnits,
                    estTakeCny = estTakeCny,
                    totalReviews = updatedReviews?.totalReviews ?: 0,
                    nowMillis = now
                )
                generatedAlerts += msEval.alerts

                repository.updateGameTelemetry(game.appId) { t ->
                    t.copy(
                        ccu = updatedCcu,
                        reviews = updatedReviews,
                        reviewsBaselineSeeded = updatedReviewsSeeded,
                        seenReviewIds = updatedSeen,
                        seenReviewVerdicts = updatedVerdicts,
                        seenReviewUpdated = updatedTimestamps,
                        discussions = updatedDiscussions,
                        discussionsBaselineSeeded = updatedDiscSeeded,
                        seenDiscussionReplies = updatedDiscReplies,
                        storePrice = updatedPrice,
                        achievedMilestones = msEval.achieved,
                        lastPublicSyncMillis = now
                    )
                }
            }

            dispatchAlerts(generatedAlerts)
            val logSummary = if (summaryParts.isNotEmpty()) {
                "公开数据: ${summaryParts.joinToString(" · ")}"
            } else if (anySuccess) {
                "公开数据已更新 (${games.size} 个游戏)"
            } else {
                "公开数据请求失败"
            }
            repository.appendSyncLog(
                SyncLogEntry(
                    id = "pub_${trigger}_$now",
                    timestampMillis = now,
                    trigger = trigger,
                    summary = logSummary,
                    success = anySuccess
                )
            )
            SteamPulseWidgetProvider.updateAllWidgets(context)
        } finally {
            repository.setPollingNow(false)
        }
    }

    suspend fun pollDiscussionsOnly(trigger: String = "手动社区") = mutex.withLock {
        val games = repository.state.value.config.effectiveGames()
        if (games.isEmpty()) return@withLock

        repository.setPollingNow(true)
        try {
            val now = System.currentTimeMillis()
            val alerts = mutableListOf<AlertEvent>()
            val cfg = repository.state.value.config
            for (game in games) {
                val label = game.gameName.ifBlank { "App ${game.appId}" }
                val telemetry = repository.state.value.gameTelemetry[game.appId] ?: GameTelemetry()
                publicApi.fetchDiscussions(game.appId).onSuccess { topics ->
                    val discEval = DeltaDetector.evaluateDiscussions(
                        config = cfg,
                        baselineSeeded = telemetry.discussionsBaselineSeeded,
                        seenReplies = telemetry.seenDiscussionReplies,
                        topics = topics,
                        nowMillis = now,
                        gameLabel = label
                    )
                    alerts += discEval.alerts
                    repository.updateGameTelemetry(game.appId) { t ->
                        t.copy(
                            discussions = topics,
                            discussionsBaselineSeeded = discEval.baselineSeeded,
                            seenDiscussionReplies = discEval.seenReplies
                        )
                    }
                }
            }
            dispatchAlerts(alerts)
        } finally {
            repository.setPollingNow(false)
        }
    }

    suspend fun pollPortalSales(trigger: String = "自动") = mutex.withLock {
        val state = repository.state.value
        val games = state.config.effectiveGames()
        if (games.isEmpty()) return@withLock

        val cookies = readBestAvailableCookies()
        if (cookies.isBlank()) {
            for (game in games) {
                repository.updateGameTelemetry(game.appId) {
                    it.copy(
                        portalStatus = PortalSessionStatus.NOT_CONFIGURED,
                        portalStatusMessage = "尚未登录 Steamworks 后台"
                    )
                }
            }
            return@withLock
        }

        repository.setPollingNow(true)
        try {
            val now = System.currentTimeMillis()
            val generatedAlerts = mutableListOf<AlertEvent>()
            val summaryParts = mutableListOf<String>()
            var overallSuccess = true

            for (game in games) {
                val label = game.gameName.ifBlank { "App ${game.appId}" }
                val telemetry = repository.state.value.gameTelemetry[game.appId] ?: GameTelemetry()

                when (val result = portalClient.fetchTodaySales(game.appId, cookies, now)) {
                    is PortalFetchResult.Success -> {
                        if (!result.updatedCookies.isNullOrBlank()) {
                            repository.savePortalCookies(result.updatedCookies)
                        }
                        val alerts = DeltaDetector.evaluatePortalSales(
                            config = repository.state.value.config,
                            prev = telemetry.portalSales,
                            current = result.snapshot,
                            nowMillis = now,
                            gameLabel = label
                        )
                        generatedAlerts += alerts
                        repository.updateGameTelemetry(game.appId) { t ->
                            t.copy(
                                portalSales = result.snapshot,
                                lifetimeGrossUsd = result.snapshot.lifetimeGrossUsd ?: t.lifetimeGrossUsd,
                                portalStatus = PortalSessionStatus.ACTIVE,
                                portalStatusMessage = "后台连接正常（${result.snapshot.source} · PT ${result.snapshot.datePt}）",
                                portalDebugInfo = result.debugInfo,
                                lastPortalSyncMillis = now
                            )
                        }
                        if (game.appId == repository.state.value.config.appId) {
                            summaryParts += "今日 ${result.snapshot.grossUnits} 份"
                        }
                    }

                    is PortalFetchResult.SessionExpired -> {
                        overallSuccess = false
                        val wasActive = telemetry.portalStatus == PortalSessionStatus.ACTIVE
                        repository.updateGameTelemetry(game.appId) { t ->
                            t.copy(
                                portalStatus = PortalSessionStatus.EXPIRED,
                                portalStatusMessage = result.reason,
                                lastPortalSyncMillis = now
                            )
                        }
                        if (wasActive && game.appId == repository.state.value.config.appId) {
                            generatedAlerts += AlertEvent(
                                id = "session_expired_$now",
                                type = AlertType.SESSION_EXPIRED,
                                title = "Steamworks 登录态已过期",
                                message = "请打开 SteamPulse「后台」标签页重新扫码刷新登录态",
                                timestampMillis = now
                            )
                        }
                        if (game.appId == repository.state.value.config.appId) {
                            summaryParts += "登录态已过期"
                        }
                    }

                    is PortalFetchResult.ParseWarning -> {
                        overallSuccess = false
                        repository.updateGameTelemetry(game.appId) { t ->
                            t.copy(
                                portalStatus = PortalSessionStatus.PARSE_WARNING,
                                portalStatusMessage = result.reason,
                                portalDebugInfo = result.debugInfo,
                                lastPortalSyncMillis = now
                            )
                        }
                        if (game.appId == repository.state.value.config.appId) {
                            summaryParts += "页面待校准"
                        }
                    }

                    is PortalFetchResult.Error -> {
                        overallSuccess = false
                        repository.updateGameTelemetry(game.appId) { t ->
                            t.copy(
                                portalStatusMessage = "上次抓取异常：${result.message}",
                                lastPortalSyncMillis = now
                            )
                        }
                        if (game.appId == repository.state.value.config.appId) {
                            summaryParts += result.message
                        }
                    }
                }
            }

            dispatchAlerts(generatedAlerts)
            repository.appendSyncLog(
                SyncLogEntry(
                    id = "portal_${trigger}_$now",
                    timestampMillis = now,
                    trigger = trigger,
                    summary = "网页后台: ${summaryParts.joinToString(" · ").ifBlank { "完成" }}",
                    success = overallSuccess
                )
            )
            SteamPulseWidgetProvider.updateAllWidgets(context)
        } finally {
            repository.setPollingNow(false)
        }
    }

    suspend fun pollFinancialHistory(forceFull: Boolean = false): Result<Int> {
        return pollFinancialAndWishlists(trigger = if (forceFull) "全量重拉" else "财务同步", forceFull = forceFull)
    }

    suspend fun pollFinancialAndWishlists(
        trigger: String = "自动",
        forceFull: Boolean = false
    ): Result<Int> = mutex.withLock {
        val apiKey = repository.getFinancialApiKey()
        if (apiKey.isBlank()) {
            return@withLock Result.failure(IllegalStateException("尚未配置 Financial Web API Key"))
        }

        val state = repository.state.value
        val games = state.config.effectiveGames()
        val appIds = games.map { it.appId }

        repository.setPollingNow(true)
        return@withLock try {
            val now = System.currentTimeMillis()
            val existingByApp = games.associate { g ->
                g.appId to (state.gameTelemetry[g.appId]?.dailyHistory
                    ?: if (g.appId == state.config.appId) state.dailyHistory else emptyList())
            }

            val salesResult = financialApi.syncHistoryForGames(
                apiKey = apiKey,
                appIds = appIds,
                currentHighwatermark = if (forceFull) "0" else state.financialHighwatermark,
                existingByApp = if (forceFull) emptyMap() else existingByApp
            )

            salesResult.map { sync ->
                val generatedAlerts = mutableListOf<AlertEvent>()
                val cfg = repository.state.value.config

                for (game in games) {
                    val label = game.gameName.ifBlank { "App ${game.appId}" }
                    val curTelemetry = repository.state.value.gameTelemetry[game.appId] ?: GameTelemetry()
                    val prevHist = existingByApp[game.appId].orEmpty()
                    val nextHist = sync.historyByApp[game.appId] ?: prevHist

                    if (!forceFull) {
                        generatedAlerts += DeltaDetector.evaluateFinancialHistory(
                            config = cfg,
                            baselineSeeded = repository.state.value.financialBaselineSeeded,
                            prevHistory = prevHist,
                            newHistory = nextHist,
                            portalSales = curTelemetry.portalSales,
                            nowMillis = now,
                            gameLabel = label
                        )
                    }

                    var nextWishlist = curTelemetry.wishlistHistory
                    var wishlistSynced = curTelemetry.wishlistLastSyncMillis
                    if (forceFull || now - curTelemetry.wishlistLastSyncMillis >= WISHLIST_REFRESH_INTERVAL_MS) {
                        financialApi.syncRecentWishlists(
                            apiKey = apiKey,
                            appId = game.appId,
                            existing = if (forceFull) emptyList() else curTelemetry.wishlistHistory,
                            daysBack = 14
                        ).onSuccess { wl ->
                            if (!forceFull) {
                                generatedAlerts += DeltaDetector.evaluateWishlists(
                                    config = cfg,
                                    gameLabel = label,
                                    prev = curTelemetry.wishlistHistory,
                                    next = wl,
                                    nowMillis = now
                                )
                            }
                            nextWishlist = wl
                            wishlistSynced = now
                        }
                    }

                    val totalNetUnits = nextHist.sumOf { it.netUnits }
                    val estTakeCny = nextHist.sumOf { it.netRevenueUsd } *
                        (1.0 - cfg.steamCutPercent / 100.0) * cfg.usdToCnyRate
                    val msEval = DeltaDetector.evaluateMilestones(
                        config = cfg,
                        gameLabel = label,
                        achieved = curTelemetry.achievedMilestones,
                        totalNetUnits = totalNetUnits,
                        estTakeCny = estTakeCny,
                        totalReviews = curTelemetry.reviews?.totalReviews ?: 0,
                        nowMillis = now
                    )
                    generatedAlerts += msEval.alerts

                    repository.updateGameTelemetry(game.appId) { t ->
                        t.copy(
                            dailyHistory = nextHist,
                            wishlistHistory = nextWishlist,
                            wishlistLastSyncMillis = wishlistSynced,
                            achievedMilestones = msEval.achieved,
                            financialLastSyncMillis = now
                        )
                    }
                }

                repository.updateState { cur ->
                    cur.copy(
                        financialHighwatermark = sync.newHighwatermark,
                        financialBaselineSeeded = true,
                        financialLastSyncMillis = now
                    )
                }

                dispatchAlerts(generatedAlerts)
                repository.appendSyncLog(
                    SyncLogEntry(
                        id = "fin_${trigger}_$now",
                        timestampMillis = now,
                        trigger = trigger,
                        summary = "财务/愿望单: 更新 ${sync.syncedDateCount} 天",
                        success = true
                    )
                )
                SteamPulseWidgetProvider.updateAllWidgets(context)
                sync.syncedDateCount
            }.onFailure { err ->
                repository.appendSyncLog(
                    SyncLogEntry(
                        id = "fin_err_${trigger}_$now",
                        timestampMillis = now,
                        trigger = trigger,
                        summary = "财务同步失败: ${err.message}",
                        success = false
                    )
                )
            }
        } finally {
            repository.setPollingNow(false)
        }
    }

    suspend fun pollWishlistsOnly(trigger: String = "愿望单"): Result<Int> = mutex.withLock {
        val apiKey = repository.getFinancialApiKey()
        if (apiKey.isBlank()) {
            return@withLock Result.failure(IllegalStateException("尚未配置 Financial Web API Key"))
        }

        val games = repository.state.value.config.effectiveGames()
        if (games.isEmpty()) return@withLock Result.success(0)

        repository.setPollingNow(true)
        return@withLock try {
            val now = System.currentTimeMillis()
            var totalDays = 0
            val alerts = mutableListOf<AlertEvent>()

            for (game in games) {
                val label = game.gameName.ifBlank { "App ${game.appId}" }
                val telemetry = repository.state.value.gameTelemetry[game.appId] ?: GameTelemetry()
                val res = financialApi.syncRecentWishlists(
                    apiKey = apiKey,
                    appId = game.appId,
                    existing = telemetry.wishlistHistory,
                    daysBack = 14
                )
                res.onSuccess { wl ->
                    alerts += DeltaDetector.evaluateWishlists(
                        config = repository.state.value.config,
                        gameLabel = label,
                        prev = telemetry.wishlistHistory,
                        next = wl,
                        nowMillis = now
                    )
                    totalDays = maxOf(totalDays, wl.size)
                    repository.updateGameTelemetry(game.appId) { t ->
                        t.copy(wishlistHistory = wl, wishlistLastSyncMillis = now)
                    }
                }
            }

            dispatchAlerts(alerts)
            repository.appendSyncLog(
                SyncLogEntry(
                    id = "wl_${trigger}_$now",
                    timestampMillis = now,
                    trigger = trigger,
                    summary = "愿望单同步完成 ($totalDays 天记录)",
                    success = true
                )
            )
            SteamPulseWidgetProvider.updateAllWidgets(context)
            Result.success(totalDays)
        } finally {
            repository.setPollingNow(false)
        }
    }

    suspend fun sendDailyDigestIfDue(trigger: String = "定时战报", force: Boolean = false) = mutex.withLock {
        val state = repository.state.value
        val cfg = state.config
        if (!force && !cfg.dailyDigestEnabled) return@withLock
        if (cfg.effectiveGames().isEmpty()) return@withLock

        val todayStr = LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE)
        if (!force) {
            if (state.lastDailyDigestDate == todayStr) return@withLock
            val nowTime = LocalTime.now()
            val targetTime = LocalTime.of(cfg.dailyDigestHour.coerceIn(0, 23), cfg.dailyDigestMinute.coerceIn(0, 59))
            if (nowTime.isBefore(targetTime)) return@withLock
        }

        val now = System.currentTimeMillis()
        val telemetry = state.activeTelemetry()
        val game = cfg.gameName.ifBlank { "App ${cfg.appId}" }

        val todayPortal = telemetry.portalSales
        val latestFin = telemetry.dailyHistory.firstOrNull()
        val estTotalCny = telemetry.dailyHistory.sumOf { it.netRevenueUsd } *
            (1.0 - cfg.steamCutPercent / 100.0) * cfg.usdToCnyRate
        val wl7Adds = telemetry.wishlistHistory.take(7).sumOf { it.adds }
        val reviewsCount = telemetry.reviews?.totalReviews ?: 0
        val peakCcu = telemetry.ccu?.peakPlayers ?: 0

        val salesLine = when {
            todayPortal != null -> "今日(PT) ${todayPortal.grossUnits} 份 / 退 ${todayPortal.returnedUnits} 份"
            latestFin != null -> "${latestFin.date} 净售 ${latestFin.netUnits} 份"
            else -> "销量待同步"
        }
        val revLine = if (telemetry.dailyHistory.isNotEmpty()) {
            "累计预估到手 ¥${String.format(Locale.US, "%.0f", estTotalCny)}"
        } else if (telemetry.lifetimeGrossUsd != null) {
            "生涯毛收入 \$${String.format(Locale.US, "%.0f", telemetry.lifetimeGrossUsd)}"
        } else {
            "收入待同步"
        }

        val event = AlertEvent(
            id = if (force) "digest_preview_$now" else "digest_$todayStr",
            type = AlertType.DAILY_DIGEST,
            title = "📊 $game 每日战报${if (force) "（预览）" else ""}",
            message = "$salesLine · $revLine · 7日愿望单 +$wl7Adds · 评测 $reviewsCount 条 · 在线峰值 $peakCcu 人",
            timestampMillis = now
        )

        if (!force) {
            repository.updateState { it.copy(lastDailyDigestDate = todayStr) }
        }
        dispatchAlerts(listOf(event))
        repository.appendSyncLog(
            SyncLogEntry(
                id = "digest_${trigger}_$now",
                timestampMillis = now,
                trigger = trigger,
                summary = "已发送每日战报",
                success = true
            )
        )
    }

    suspend fun ingestLiveWebViewText(plainText: String): Boolean = mutex.withLock {
        val now = System.currentTimeMillis()
        val state = repository.state.value
        val activeAppId = state.config.appId
        val todayPt = portalClient.currentPacificDate()
        val parsed = SteamPortalParser.parseDomText(plainText, todayPt, now) ?: return@withLock false
        val telemetry = state.activeTelemetry()
        val alerts = DeltaDetector.evaluatePortalSales(
            config = state.config,
            prev = telemetry.portalSales,
            current = parsed,
            nowMillis = now,
            gameLabel = state.config.gameName
        )
        repository.updateGameTelemetry(activeAppId) { t ->
            t.copy(
                portalSales = parsed,
                portalStatus = PortalSessionStatus.ACTIVE,
                portalStatusMessage = "后台连接正常（WEB_DOM · PT ${parsed.datePt}）",
                lastPortalSyncMillis = now
            )
        }
        dispatchAlerts(alerts)
        SteamPulseWidgetProvider.updateAllWidgets(context)
        true
    }

    private fun readBestAvailableCookies(): String {
        val saved = repository.getPortalCookies()
        val webViewCookies = runCatching {
            val cm = CookieManager.getInstance()
            val partner = cm.getCookie("https://partner.steampowered.com").orEmpty()
            val steam = cm.getCookie("https://steampowered.com").orEmpty()
            mergeCookieHeaders(saved, partner, steam)
        }.getOrElse { saved }
        return webViewCookies.ifBlank { saved }
    }

    private fun mergeCookieHeaders(vararg sources: String): String {
        val map = linkedMapOf<String, String>()
        for (src in sources) {
            src.split(";").forEach { pair ->
                val trimmed = pair.trim()
                val eq = trimmed.indexOf('=')
                if (eq > 0) {
                    val k = trimmed.substring(0, eq).trim()
                    val v = trimmed.substring(eq + 1).trim()
                    if (k.isNotEmpty() && v.isNotEmpty()) {
                        map[k] = v
                    }
                }
            }
        }
        return map.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    private fun dispatchAlerts(alerts: List<AlertEvent>) {
        if (alerts.isEmpty()) return
        repository.appendAlerts(alerts)
        alerts.forEach { event ->
            NotificationHelper.postAlertNotification(context, event)
        }
    }

    companion object {
        private const val WISHLIST_REFRESH_INTERVAL_MS = 60 * 60_000L
        private const val PRICE_REFRESH_INTERVAL_MS = 60 * 60_000L
    }
}
