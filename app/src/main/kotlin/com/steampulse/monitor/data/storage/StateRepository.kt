package com.steampulse.monitor.data.storage

import android.content.Context
import android.content.SharedPreferences
import com.steampulse.monitor.data.model.AlertEvent
import com.steampulse.monitor.data.model.AppConfig
import com.steampulse.monitor.data.model.DailySalesRecord
import com.steampulse.monitor.data.model.GameEntry
import com.steampulse.monitor.data.model.GameTelemetry
import com.steampulse.monitor.data.model.MonitorState
import com.steampulse.monitor.data.model.SyncLogEntry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class StateRepository(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val lock = Any()

    private val _state = MutableStateFlow(loadInitialState())
    val state: StateFlow<MonitorState> = _state.asStateFlow()

    private fun loadInitialState(): MonitorState {
        val raw = prefs.getString(KEY_STATE_JSON, null)
        val decoded = if (!raw.isNullOrBlank()) {
            runCatching { json.decodeFromString<MonitorState>(raw) }.getOrElse { MonitorState() }
        } else {
            MonitorState()
        }

        val migrated = migrateState(decoded)
        if (migrated != decoded) {
            persistState(migrated)
        }

        val hasApiKey = getFinancialApiKey().isNotBlank()
        return migrated.copy(
            hasFinancialApiKey = hasApiKey,
            isPollingNow = false
        )
    }

    private fun persistState(newState: MonitorState) {
        val toSave = newState.copy(isPollingNow = false)
        val encoded = json.encodeToString(toSave)
        prefs.edit().putString(KEY_STATE_JSON, encoded).apply()
    }

    fun updateState(transform: (MonitorState) -> MonitorState) {
        synchronized(lock) {
            _state.update { current ->
                val updated = syncActiveMirror(transform(current))
                persistState(updated)
                updated
            }
        }
    }

    fun setPollingNow(polling: Boolean) {
        _state.update { it.copy(isPollingNow = polling) }
    }

    fun updateConfig(transform: (AppConfig) -> AppConfig) {
        updateState { current ->
            val nextCfg = transform(current.config)
            val normalizedGames = nextCfg.effectiveGames()
            val updatedConfig = if (nextCfg.appId > 0L && normalizedGames.isNotEmpty()) {
                val activeGame = normalizedGames.firstOrNull { it.appId == nextCfg.appId } ?: normalizedGames.first()
                nextCfg.copy(
                    appId = activeGame.appId,
                    gameName = activeGame.gameName.ifBlank { nextCfg.gameName },
                    games = normalizedGames
                )
            } else {
                nextCfg.copy(games = normalizedGames)
            }
            current.copy(config = updatedConfig)
        }
    }

    fun updateGameTelemetry(appId: Long, transform: (GameTelemetry) -> GameTelemetry) {
        if (appId <= 0L) return
        updateState { current ->
            val existing = current.gameTelemetry[appId] ?: if (appId == current.config.appId) {
                current.activeTelemetry()
            } else {
                GameTelemetry()
            }
            val nextTelemetry = transform(existing)
            val nextMap = current.gameTelemetry.toMutableMap()
            nextMap[appId] = nextTelemetry
            current.copy(gameTelemetry = nextMap)
        }
    }

    fun switchActiveGame(appId: Long) {
        updateState { current ->
            val target = current.config.effectiveGames().firstOrNull { it.appId == appId } ?: return@updateState current
            val nextCfg = current.config.copy(
                appId = target.appId,
                gameName = target.gameName.ifBlank { "App ${target.appId}" }
            )
            current.copy(config = nextCfg)
        }
    }

    fun addGame(appId: Long, gameName: String, setAsActive: Boolean = true) {
        if (appId <= 0L) return
        updateState { current ->
            val cleanName = gameName.trim().ifBlank { "App $appId" }
            val existing = current.config.effectiveGames().toMutableList()
            val idx = existing.indexOfFirst { it.appId == appId }
            val entry = GameEntry(appId = appId, gameName = cleanName)
            if (idx >= 0) {
                existing[idx] = entry
            } else {
                existing.add(entry)
            }
            val nextAppId = if (setAsActive || current.config.appId <= 0L) appId else current.config.appId
            val nextName = if (nextAppId == appId) cleanName else current.config.gameName
            val nextMap = current.gameTelemetry.toMutableMap()
            if (!nextMap.containsKey(appId)) {
                nextMap[appId] = GameTelemetry()
            }
            current.copy(
                config = current.config.copy(
                    appId = nextAppId,
                    gameName = nextName,
                    games = existing
                ),
                gameTelemetry = nextMap
            )
        }
    }

    fun removeGame(appId: Long) {
        updateState { current ->
            val remaining = current.config.effectiveGames().filterNot { it.appId == appId }
            val nextMap = current.gameTelemetry.toMutableMap().apply { remove(appId) }
            val nextActive = if (current.config.appId == appId) {
                remaining.firstOrNull()
            } else {
                remaining.firstOrNull { it.appId == current.config.appId } ?: remaining.firstOrNull()
            }
            current.copy(
                config = current.config.copy(
                    appId = nextActive?.appId ?: 0L,
                    gameName = nextActive?.gameName ?: "未设置游戏",
                    games = remaining
                ),
                gameTelemetry = nextMap
            )
        }
    }

    fun setMonitoringEnabled(enabled: Boolean) {
        updateState { it.copy(monitoringEnabled = enabled) }
    }

    fun saveFinancialApiKey(apiKey: String) {
        val trimmed = apiKey.trim()
        val encrypted = if (trimmed.isEmpty()) "" else CryptoHelper.encrypt(trimmed)
        prefs.edit().putString(KEY_FINANCIAL_API_KEY, encrypted).apply()
        updateState { it.copy(hasFinancialApiKey = trimmed.isNotEmpty()) }
    }

    fun getFinancialApiKey(): String {
        val encrypted = prefs.getString(KEY_FINANCIAL_API_KEY, "") ?: ""
        return CryptoHelper.decrypt(encrypted)
    }

    fun savePortalCookies(cookies: String) {
        val trimmed = cookies.trim()
        val encrypted = if (trimmed.isEmpty()) "" else CryptoHelper.encrypt(trimmed)
        prefs.edit().putString(KEY_PORTAL_COOKIES, encrypted).apply()
    }

    fun getPortalCookies(): String {
        val encrypted = prefs.getString(KEY_PORTAL_COOKIES, "") ?: ""
        return CryptoHelper.decrypt(encrypted)
    }

    fun appendAlerts(newAlerts: List<AlertEvent>) {
        if (newAlerts.isEmpty()) return
        updateState { current ->
            val merged = (newAlerts.sortedByDescending { it.timestampMillis } + current.alerts)
                .distinctBy { it.id }
                .take(MAX_ALERTS)
            current.copy(alerts = merged)
        }
    }

    fun clearAlerts() {
        updateState { it.copy(alerts = emptyList()) }
    }

    fun appendSyncLog(entry: SyncLogEntry) {
        updateState { current ->
            val merged = (listOf(entry) + current.syncLogs)
                .distinctBy { it.id }
                .take(MAX_SYNC_LOGS)
            current.copy(syncLogs = merged)
        }
    }

    companion object {
        private const val PREFS_NAME = "steampulse_state_prefs"
        private const val KEY_STATE_JSON = "monitor_state_json"
        private const val KEY_FINANCIAL_API_KEY = "enc_financial_api_key"
        private const val KEY_PORTAL_COOKIES = "enc_portal_cookies"
        private const val MAX_ALERTS = 150
        private const val MAX_SYNC_LOGS = 40

        fun migrateState(decoded: MonitorState): MonitorState {
            var state = decoded

            fun repairHistory(list: List<DailySalesRecord>): Pair<List<DailySalesRecord>, Boolean> {
                var changed = false
                val fixed = list.map { r ->
                    if (r.returnedUnits < 0 || r.netUnits > r.grossUnits) {
                        changed = true
                        val absRet = kotlin.math.abs(r.returnedUnits)
                        r.copy(returnedUnits = absRet, netUnits = r.grossUnits - absRet)
                    } else {
                        r
                    }
                }
                return fixed to changed
            }

            val (fixedLegacyHistory, legacyChanged) = repairHistory(state.dailyHistory)
            if (legacyChanged) {
                state = state.copy(dailyHistory = fixedLegacyHistory, financialHighwatermark = "0")
            }

            if (state.dailyHistory.isNotEmpty() && !state.financialBaselineSeeded) {
                state = state.copy(financialBaselineSeeded = true)
            }

            val effectiveGames = state.config.effectiveGames()
            if (effectiveGames != state.config.games) {
                state = state.copy(config = state.config.copy(games = effectiveGames))
            }

            val telemetryMap = state.gameTelemetry.toMutableMap()
            var telemetryChanged = false
            for ((id, t) in telemetryMap.entries.toList()) {
                var nextT = t
                val (fixedHist, histChanged) = repairHistory(t.dailyHistory)
                if (histChanged) {
                    nextT = nextT.copy(dailyHistory = fixedHist)
                }
                val reviewList = nextT.reviews?.recentReviews.orEmpty()
                if (nextT.seenReviewVerdicts.isEmpty() && reviewList.isNotEmpty()) {
                    nextT = nextT.copy(
                        seenReviewVerdicts = reviewList.associate { it.recommendationId to it.votedUp },
                        seenReviewUpdated = reviewList.associate { it.recommendationId to it.timestampUpdated }
                    )
                }
                if (nextT != t) {
                    telemetryMap[id] = nextT
                    telemetryChanged = true
                }
            }

            val activeId = state.config.appId
            if (activeId > 0L && !telemetryMap.containsKey(activeId)) {
                telemetryMap[activeId] = GameTelemetry(
                    portalSales = state.latestPortalSales,
                    portalStatus = state.portalStatus,
                    portalStatusMessage = state.portalStatusMessage,
                    portalDebugInfo = state.portalDebugInfo,
                    lifetimeGrossUsd = state.latestPortalSales?.lifetimeGrossUsd,
                    ccu = state.latestCcu,
                    reviews = state.latestReviews,
                    reviewsBaselineSeeded = state.reviewsBaselineSeeded,
                    seenReviewIds = state.seenReviewIds,
                    dailyHistory = state.dailyHistory,
                    financialLastSyncMillis = state.financialLastSyncMillis,
                    lastPublicSyncMillis = state.lastPublicSyncMillis,
                    lastPortalSyncMillis = state.lastPortalSyncMillis
                )
                telemetryChanged = true
            }

            if (telemetryChanged) {
                state = state.copy(gameTelemetry = telemetryMap)
            }

            return syncActiveMirror(state)
        }

        private fun syncActiveMirror(state: MonitorState): MonitorState {
            val activeId = state.config.appId
            val active = if (activeId > 0L) state.gameTelemetry[activeId] else null
            return if (active != null) {
                state.copy(
                    portalStatus = active.portalStatus,
                    portalStatusMessage = active.portalStatusMessage,
                    portalDebugInfo = active.portalDebugInfo,
                    latestPortalSales = active.portalSales,
                    latestCcu = active.ccu,
                    latestReviews = active.reviews,
                    reviewsBaselineSeeded = active.reviewsBaselineSeeded,
                    seenReviewIds = active.seenReviewIds,
                    dailyHistory = active.dailyHistory,
                    financialLastSyncMillis = active.financialLastSyncMillis,
                    lastPublicSyncMillis = active.lastPublicSyncMillis,
                    lastPortalSyncMillis = active.lastPortalSyncMillis
                )
            } else {
                state
            }
        }
    }
}
