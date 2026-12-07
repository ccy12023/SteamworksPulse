package com.steampulse.monitor.data.model

import kotlinx.serialization.Serializable

@Serializable
data class GameEntry(
    val appId: Long,
    val gameName: String = ""
)

@Serializable
data class AppConfig(
    val appId: Long = 0L,
    val gameName: String = "未设置游戏",
    val games: List<GameEntry> = emptyList(),
    val portalPollMinutes: Int = 20,
    val publicPollMinutes: Int = 5,
    val notifySales: Boolean = true,
    val notifyRefunds: Boolean = true,
    val notifyReviews: Boolean = true,
    val notifyCcu: Boolean = true,
    val notifyWishlist: Boolean = true,
    val notifyDiscussions: Boolean = true,
    val notifyMilestones: Boolean = true,
    val dailyDigestEnabled: Boolean = true,
    val dailyDigestHour: Int = 22,
    val dailyDigestMinute: Int = 0,
    val targetUnits: Int = 1000,
    val targetRevenueCny: Double = 50000.0,
    val targetReviews: Int = 10,
    val ccuSpikeThreshold: Int = 10,
    val autoStartOnBoot: Boolean = true,
    val usdToCnyRate: Double = 7.25,
    val steamCutPercent: Int = 30
) {
    fun effectiveGames(): List<GameEntry> {
        val list = games.filter { it.appId > 0L }.distinctBy { it.appId }.toMutableList()
        if (appId > 0L && list.none { it.appId == appId }) {
            list.add(0, GameEntry(appId = appId, gameName = gameName))
        }
        return list
    }
}

@Serializable
data class PortalSalesSnapshot(
    val datePt: String,
    val grossUnits: Int,
    val returnedUnits: Int,
    val netUnits: Int,
    val grossRevenueUsd: Double,
    val netRevenueUsd: Double,
    val source: String,
    val fetchedAtMillis: Long,
    val lifetimeGrossUsd: Double? = null
)

@Serializable
data class DailySalesRecord(
    val date: String,
    val grossUnits: Int,
    val returnedUnits: Int,
    val netUnits: Int,
    val grossRevenueUsd: Double,
    val netRevenueUsd: Double,
    val topCountries: Map<String, Int> = emptyMap()
)

@Serializable
data class WishlistDayRecord(
    val date: String,
    val adds: Int,
    val deletes: Int,
    val purchases: Int,
    val gifts: Int,
    val addsWindows: Int = 0,
    val addsMac: Int = 0,
    val addsLinux: Int = 0,
    val topCountries: Map<String, Int> = emptyMap()
)

@Serializable
data class ReviewItem(
    val recommendationId: String,
    val votedUp: Boolean,
    val language: String,
    val reviewText: String,
    val playtimeHours: Double,
    val timestampCreated: Long,
    val timestampUpdated: Long = 0L,
    val steamPurchase: Boolean = true,
    val refunded: Boolean = false,
    val earlyAccess: Boolean = false,
    val votesUp: Int = 0
)

@Serializable
data class DiscussionTopic(
    val topicId: String,
    val title: String,
    val author: String,
    val replyCount: Int,
    val lastPostTimestamp: Long,
    val url: String
)

@Serializable
data class StorePriceInfo(
    val currency: String = "CNY",
    val initialFormatted: String = "",
    val finalFormatted: String = "",
    val discountPercent: Int = 0,
    val discountEndTimestamp: Long? = null,
    val fetchedAtMillis: Long = 0L
)

@Serializable
data class ReviewSummary(
    val totalPositive: Int = 0,
    val totalNegative: Int = 0,
    val totalReviews: Int = 0,
    val reviewScoreDesc: String = "",
    val recentReviews: List<ReviewItem> = emptyList(),
    val fetchedAtMillis: Long = 0L
)

@Serializable
data class CcuSnapshot(
    val currentPlayers: Int = 0,
    val peakPlayers: Int = 0,
    val fetchedAtMillis: Long = 0L
)

@Serializable
enum class AlertType {
    SALE,
    REFUND,
    REVIEW_POSITIVE,
    REVIEW_NEGATIVE,
    CCU_PEAK,
    CCU_SPIKE,
    WISHLIST,
    DISCUSSION,
    MILESTONE,
    DAILY_DIGEST,
    SESSION_EXPIRED,
    ERROR
}

@Serializable
data class AlertEvent(
    val id: String,
    val type: AlertType,
    val title: String,
    val message: String,
    val timestampMillis: Long
)

@Serializable
data class SyncLogEntry(
    val id: String,
    val timestampMillis: Long,
    val trigger: String,
    val summary: String,
    val success: Boolean
)

@Serializable
enum class PortalSessionStatus {
    NOT_CONFIGURED,
    ACTIVE,
    EXPIRED,
    PARSE_WARNING
}

@Serializable
data class GameTelemetry(
    val portalSales: PortalSalesSnapshot? = null,
    val portalStatus: PortalSessionStatus = PortalSessionStatus.NOT_CONFIGURED,
    val portalStatusMessage: String = "尚未登录 Steamworks 后台",
    val portalDebugInfo: String = "",
    val lifetimeGrossUsd: Double? = null,
    val ccu: CcuSnapshot? = null,
    val reviews: ReviewSummary? = null,
    val reviewsBaselineSeeded: Boolean = false,
    val seenReviewIds: Set<String> = emptySet(),
    val seenReviewVerdicts: Map<String, Boolean> = emptyMap(),
    val seenReviewUpdated: Map<String, Long> = emptyMap(),
    val discussions: List<DiscussionTopic> = emptyList(),
    val discussionsBaselineSeeded: Boolean = false,
    val seenDiscussionReplies: Map<String, Int> = emptyMap(),
    val storePrice: StorePriceInfo? = null,
    val achievedMilestones: Set<String> = emptySet(),
    val dailyHistory: List<DailySalesRecord> = emptyList(),
    val wishlistHistory: List<WishlistDayRecord> = emptyList(),
    val wishlistLastSyncMillis: Long = 0L,
    val financialLastSyncMillis: Long = 0L,
    val lastPublicSyncMillis: Long = 0L,
    val lastPortalSyncMillis: Long = 0L
)

@Serializable
data class MonitorState(
    val config: AppConfig = AppConfig(),
    val monitoringEnabled: Boolean = false,
    val hasFinancialApiKey: Boolean = false,
    val portalStatus: PortalSessionStatus = PortalSessionStatus.NOT_CONFIGURED,
    val portalStatusMessage: String = "尚未登录 Steamworks 后台",
    val latestPortalSales: PortalSalesSnapshot? = null,
    val latestCcu: CcuSnapshot? = null,
    val latestReviews: ReviewSummary? = null,
    val reviewsBaselineSeeded: Boolean = false,
    val seenReviewIds: Set<String> = emptySet(),
    val financialHighwatermark: String = "0",
    val financialBaselineSeeded: Boolean = false,
    val financialLastSyncMillis: Long = 0L,
    val dailyHistory: List<DailySalesRecord> = emptyList(),
    val alerts: List<AlertEvent> = emptyList(),
    val lastPublicSyncMillis: Long = 0L,
    val lastPortalSyncMillis: Long = 0L,
    val nextPublicSyncMillis: Long = 0L,
    val nextPortalSyncMillis: Long = 0L,
    val lastDailyDigestDate: String = "",
    val portalDebugInfo: String = "",
    val gameTelemetry: Map<Long, GameTelemetry> = emptyMap(),
    val syncLogs: List<SyncLogEntry> = emptyList(),
    val isPollingNow: Boolean = false
) {
    fun activeTelemetry(): GameTelemetry {
        val fromMap = gameTelemetry[config.appId]
        if (fromMap != null) return fromMap
        return GameTelemetry(
            portalSales = latestPortalSales,
            portalStatus = portalStatus,
            portalStatusMessage = portalStatusMessage,
            portalDebugInfo = portalDebugInfo,
            lifetimeGrossUsd = latestPortalSales?.lifetimeGrossUsd,
            ccu = latestCcu,
            reviews = latestReviews,
            reviewsBaselineSeeded = reviewsBaselineSeeded,
            seenReviewIds = seenReviewIds,
            dailyHistory = dailyHistory,
            financialLastSyncMillis = financialLastSyncMillis,
            lastPublicSyncMillis = lastPublicSyncMillis,
            lastPortalSyncMillis = lastPortalSyncMillis
        )
    }
}
