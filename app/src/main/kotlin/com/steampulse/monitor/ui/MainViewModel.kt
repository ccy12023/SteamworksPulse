package com.steampulse.monitor.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.steampulse.monitor.SteamPulseApp
import com.steampulse.monitor.data.model.AppConfig
import com.steampulse.monitor.data.model.DailySalesRecord
import com.steampulse.monitor.data.model.MonitorState
import com.steampulse.monitor.data.model.PortalSessionStatus
import com.steampulse.monitor.data.model.WishlistDayRecord
import com.steampulse.monitor.service.NotificationHelper
import com.steampulse.monitor.service.SteamMonitorService
import com.steampulse.monitor.service.SteamSyncWorker
import com.steampulse.monitor.util.ExportHelper
import com.steampulse.monitor.util.ReportCardRenderer
import com.steampulse.monitor.widget.SteamPulseWidgetProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app: SteamPulseApp
        get() = getApplication()

    val state: StateFlow<MonitorState>
        get() = app.repository.state

    val isServiceRunning: StateFlow<Boolean>
        get() = SteamMonitorService.isRunning

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val _isTestingKey = MutableStateFlow(false)
    val isTestingKey: StateFlow<Boolean> = _isTestingKey.asStateFlow()

    private val _translatedReviews = MutableStateFlow<Map<String, String>>(emptyMap())
    val translatedReviews: StateFlow<Map<String, String>> = _translatedReviews.asStateFlow()

    private val _translatingReviewIds = MutableStateFlow<Set<String>>(emptySet())
    val translatingReviewIds: StateFlow<Set<String>> = _translatingReviewIds.asStateFlow()

    fun consumeToast() {
        _toastMessage.value = null
    }

    private fun showToast(msg: String) {
        _toastMessage.value = msg
    }

    fun getStoredFinancialApiKey(): String = app.repository.getFinancialApiKey()

    fun toggleMonitoring(enabled: Boolean) {
        val games = state.value.config.effectiveGames()
        if (enabled && games.isEmpty()) {
            showToast("请先在「设置」中添加至少一个 Steam AppID")
            return
        }
        if (enabled) {
            SteamSyncWorker.schedule(app)
            SteamMonitorService.start(app)
            showToast("已开启后台双保险监控（Alarm + WorkManager）")
        } else {
            SteamSyncWorker.cancel(app)
            SteamMonitorService.stop(app)
            showToast("已停止后台监控")
        }
    }

    fun pollNow() {
        if (state.value.config.effectiveGames().isEmpty()) {
            showToast("请先在「设置」中填写 AppID")
            return
        }
        viewModelScope.launch {
            app.pollCoordinator.pollAll(
                trigger = "手动",
                includeFinancial = state.value.hasFinancialApiKey
            )
            showToast("已完成一次数据刷新")
        }
    }

    fun pollReviewsNow() {
        if (state.value.config.effectiveGames().isEmpty()) {
            showToast("请先在「设置」中填写 AppID")
            return
        }
        viewModelScope.launch {
            app.pollCoordinator.pollPublicMetrics(trigger = "手动评测")
            showToast("已刷新最新玩家评测")
        }
    }

    fun syncFinancialNow(forceFull: Boolean = false) {
        if (!state.value.hasFinancialApiKey) {
            showToast("请先在「设置」中保存 Financial Web API Key")
            return
        }
        viewModelScope.launch {
            val result = app.pollCoordinator.pollFinancialHistory(forceFull = forceFull)
            result.onSuccess { count ->
                val prefix = if (forceFull) "全量重拉完成" else "财务 API 同步完成"
                showToast("$prefix（更新 $count 天数据）")
            }.onFailure { err ->
                showToast("财务同步失败：${err.message}")
            }
        }
    }

    fun syncWishlistsNow() {
        if (!state.value.hasFinancialApiKey) {
            showToast("请先在「设置」中保存 Financial Web API Key")
            return
        }
        viewModelScope.launch {
            val result = app.pollCoordinator.pollWishlistsOnly(trigger = "手动愿望单")
            result.onSuccess { days ->
                showToast("愿望单同步完成（已获取 $days 天记录）")
            }.onFailure { err ->
                showToast("愿望单同步失败：${err.message}")
            }
        }
    }

    fun switchActiveGame(appId: Long) {
        app.repository.switchActiveGame(appId)
        SteamPulseWidgetProvider.updateAllWidgets(app)
    }

    fun addGame(appIdText: String, gameName: String) {
        val parsedId = appIdText.trim().toLongOrNull()
        if (parsedId == null || parsedId <= 0L) {
            showToast("请输入有效的数字 AppID")
            return
        }
        app.repository.addGame(parsedId, gameName, setAsActive = true)
        SteamPulseWidgetProvider.updateAllWidgets(app)
        showToast("已添加并切换到 ${gameName.ifBlank { "App $parsedId" }}")
    }

    fun removeGame(appId: Long) {
        app.repository.removeGame(appId)
        SteamPulseWidgetProvider.updateAllWidgets(app)
        showToast("已移除该游戏")
    }

    fun updateCurrencySettings(rateText: String, cutText: String) {
        val rate = rateText.trim().toDoubleOrNull()?.coerceIn(1.0, 20.0) ?: 7.25
        val cut = cutText.trim().toIntOrNull()?.coerceIn(0, 60) ?: 30
        app.repository.updateConfig { cur ->
            cur.copy(usdToCnyRate = rate, steamCutPercent = cut)
        }
        SteamPulseWidgetProvider.updateAllWidgets(app)
        showToast("已更新汇率 ($rate) 与分成 ($cut%)")
    }

    fun fetchGameNameFromStore(appIdText: String, onResolved: (String) -> Unit) {
        val appId = appIdText.trim().toLongOrNull()
        if (appId == null || appId <= 0L) {
            showToast("请输入有效的数字 AppID")
            return
        }
        viewModelScope.launch {
            app.publicApi.fetchGameName(appId).onSuccess { name ->
                if (!name.isNullOrBlank()) {
                    onResolved(name)
                    showToast("已获取游戏名：$name")
                } else {
                    showToast("未查到 AppID=$appId（若尚未公开商店页面可手动填写）")
                }
            }.onFailure { err ->
                showToast("查询失败：${err.message}")
            }
        }
    }

    fun saveFinancialApiKey(apiKey: String) {
        app.repository.saveFinancialApiKey(apiKey)
        showToast(if (apiKey.isBlank()) "已清除 Financial API Key" else "已加密保存 Financial API Key")
    }

    fun testFinancialApiKey(apiKey: String) {
        val trimmed = apiKey.trim()
        if (trimmed.isBlank()) {
            showToast("请先输入 Financial API Key")
            return
        }
        viewModelScope.launch {
            _isTestingKey.value = true
            try {
                val res = app.financialApi.getChangedDates(trimmed, "0")
                res.onSuccess { resp ->
                    app.repository.saveFinancialApiKey(trimmed)
                    showToast("连接成功！共发现 ${resp.dates.size} 个有变动日期，已保存 Key")
                }.onFailure { err ->
                    showToast("连接失败：${err.message}")
                }
            } finally {
                _isTestingKey.value = false
            }
        }
    }

    fun updateConfig(transform: (AppConfig) -> AppConfig) {
        val prevConfig = state.value.config
        app.repository.updateConfig(transform)
        val newConfig = state.value.config
        if (SteamMonitorService.isRunning.value &&
            (prevConfig.portalPollMinutes != newConfig.portalPollMinutes ||
                prevConfig.publicPollMinutes != newConfig.publicPollMinutes)
        ) {
            SteamMonitorService.reschedule(app)
        }
        if (prevConfig.dailyDigestEnabled != newConfig.dailyDigestEnabled ||
            prevConfig.dailyDigestHour != newConfig.dailyDigestHour ||
            prevConfig.dailyDigestMinute != newConfig.dailyDigestMinute
        ) {
            SteamMonitorService.scheduleDailyDigestAlarmFromContext(app)
        }
    }

    fun pollDiscussionsNow() {
        if (state.value.config.effectiveGames().isEmpty()) {
            showToast("请先在「设置」中填写 AppID")
            return
        }
        viewModelScope.launch {
            app.pollCoordinator.pollDiscussionsOnly(trigger = "手动社区")
            showToast("已刷新社区讨论区")
        }
    }

    fun translateReview(recommendationId: String, text: String) {
        if (text.isBlank()) return
        if (_translatingReviewIds.value.contains(recommendationId)) return
        viewModelScope.launch {
            _translatingReviewIds.update { it + recommendationId }
            try {
                app.publicApi.translateTextToChinese(text).onSuccess { translated ->
                    _translatedReviews.update { it + (recommendationId to translated) }
                }.onFailure { err ->
                    showToast("翻译失败：${err.message}")
                }
            } finally {
                _translatingReviewIds.update { it - recommendationId }
            }
        }
    }

    fun updateMilestoneTargets(unitsText: String, revenueCnyText: String, reviewsText: String) {
        val units = unitsText.trim().toIntOrNull()?.coerceAtLeast(1) ?: 1000
        val rev = revenueCnyText.trim().toDoubleOrNull()?.coerceAtLeast(100.0) ?: 50000.0
        val revs = reviewsText.trim().toIntOrNull()?.coerceAtLeast(1) ?: 10
        app.repository.updateConfig {
            it.copy(targetUnits = units, targetRevenueCny = rev, targetReviews = revs)
        }
        showToast("已更新里程碑目标")
    }

    fun sendDailyDigestPreview() {
        if (state.value.config.effectiveGames().isEmpty()) {
            showToast("请先配置游戏 AppID")
            return
        }
        viewModelScope.launch {
            app.pollCoordinator.sendDailyDigestIfDue(trigger = "预览战报", force = true)
            showToast("已发送战报预览通知")
        }
    }

    fun exportSalesCsv(records: List<DailySalesRecord>) {
        if (records.isEmpty()) {
            showToast("暂无销量历史可导出")
            return
        }
        val cfg = state.value.config
        val name = cfg.gameName.ifBlank { "App_${cfg.appId}" }
        viewModelScope.launch {
            runCatching {
                val file = withContext(Dispatchers.IO) {
                    val csv = ExportHelper.buildSalesCsv(name, records, cfg.usdToCnyRate, cfg.steamCutPercent)
                    ExportHelper.writeCsvFile(app, "steampulse_sales_${cfg.appId}.csv", csv)
                }
                ExportHelper.launchCsvShare(app, file)
            }.onFailure { err ->
                showToast("导出失败：${err.message}")
            }
        }
    }

    fun exportWishlistCsv(records: List<WishlistDayRecord>) {
        if (records.isEmpty()) {
            showToast("暂无愿望单记录可导出")
            return
        }
        val cfg = state.value.config
        val name = cfg.gameName.ifBlank { "App_${cfg.appId}" }
        viewModelScope.launch {
            runCatching {
                val file = withContext(Dispatchers.IO) {
                    val csv = ExportHelper.buildWishlistCsv(name, records)
                    ExportHelper.writeCsvFile(app, "steampulse_wishlist_${cfg.appId}.csv", csv)
                }
                ExportHelper.launchCsvShare(app, file)
            }.onFailure { err ->
                showToast("导出失败：${err.message}")
            }
        }
    }

    fun shareReportImage(records: List<DailySalesRecord>, rangeLabel: String) {
        val st = state.value
        if (st.config.appId <= 0L) {
            showToast("请先配置游戏 AppID")
            return
        }
        val gameName = st.config.gameName.ifBlank { "App ${st.config.appId}" }
        viewModelScope.launch {
            runCatching {
                val file = withContext(Dispatchers.IO) {
                    ReportCardRenderer.renderReportImageFile(app, st, records, rangeLabel)
                }
                ReportCardRenderer.launchImageShare(app, file, gameName, rangeLabel)
            }.onFailure { err ->
                showToast("生成战报图失败：${err.message}")
            }
        }
    }

    fun onWebViewSynced(cookies: String, domText: String?) {
        if (cookies.isBlank()) {
            showToast("未读取到登录 Cookie，请先在页面中完成 Steam 登录")
            return
        }
        app.repository.savePortalCookies(cookies)
        viewModelScope.launch {
            val extracted = if (!domText.isNullOrBlank()) {
                app.pollCoordinator.ingestLiveWebViewText(domText)
            } else {
                false
            }
            if (extracted) {
                showToast("登录态已保存，并成功提取当前页面销量！")
            } else {
                val activeId = state.value.config.appId
                app.repository.updateGameTelemetry(activeId) {
                    it.copy(
                        portalStatus = PortalSessionStatus.ACTIVE,
                        portalStatusMessage = "已保存 Steamworks 登录态，正在后台尝试同步..."
                    )
                }
                app.pollCoordinator.pollPortalSales(trigger = "登录同步")
                showToast("登录态已保存，已触发后台销量同步")
            }
        }
    }

    fun clearAlerts() {
        app.repository.clearAlerts()
    }

    fun sendTestNotification() {
        NotificationHelper.sendTestSaleNotification(app, state.value.config.gameName)
        showToast("已发送测试销量通知（使用系统默认提示音）")
    }
}
