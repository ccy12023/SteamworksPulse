package com.steampulse.monitor.domain

import com.steampulse.monitor.data.model.AlertEvent
import com.steampulse.monitor.data.model.AlertType
import com.steampulse.monitor.data.model.AppConfig
import com.steampulse.monitor.data.model.CcuSnapshot
import com.steampulse.monitor.data.model.DailySalesRecord
import com.steampulse.monitor.data.model.DiscussionTopic
import com.steampulse.monitor.data.model.PortalSalesSnapshot
import com.steampulse.monitor.data.model.ReviewSummary
import com.steampulse.monitor.data.model.WishlistDayRecord
import java.util.Locale

data class ReviewEvaluation(
    val baselineSeeded: Boolean,
    val seenIds: Set<String>,
    val verdicts: Map<String, Boolean>,
    val updatedTimestamps: Map<String, Long>,
    val alerts: List<AlertEvent>
)

data class DiscussionEvaluation(
    val baselineSeeded: Boolean,
    val seenReplies: Map<String, Int>,
    val alerts: List<AlertEvent>
)

data class MilestoneEvaluation(
    val achieved: Set<String>,
    val alerts: List<AlertEvent>
)

object DeltaDetector {
    private const val MILESTONE_SEEDED_SENTINEL = "_seeded"

    fun evaluatePortalSales(
        config: AppConfig,
        prev: PortalSalesSnapshot?,
        current: PortalSalesSnapshot,
        nowMillis: Long = System.currentTimeMillis(),
        gameLabel: String? = null
    ): List<AlertEvent> {
        if (prev == null) {
            return emptyList()
        }

        val alerts = mutableListOf<AlertEvent>()
        val game = gameLabel?.ifBlank { null } ?: config.gameName.ifBlank { "App ${config.appId}" }

        if (prev.datePt == current.datePt) {
            val deltaUnits = current.grossUnits - prev.grossUnits
            if (config.notifySales && deltaUnits > 0) {
                val deltaRev = kotlin.math.max(0.0, current.grossRevenueUsd - prev.grossRevenueUsd)
                alerts += AlertEvent(
                    id = "sale_${game}_${current.datePt}_${current.grossUnits}_$nowMillis",
                    type = AlertType.SALE,
                    title = "🎉 $game 新卖出 +$deltaUnits 份！",
                    message = "今日累计 ${current.grossUnits} 份 (+\$${formatUsd(deltaRev)}，今日总计 \$${formatUsd(current.grossRevenueUsd)})",
                    timestampMillis = nowMillis
                )
            }

            val deltaRefunds = current.returnedUnits - prev.returnedUnits
            if (config.notifyRefunds && deltaRefunds > 0) {
                alerts += AlertEvent(
                    id = "refund_${game}_${current.datePt}_${current.returnedUnits}_$nowMillis",
                    type = AlertType.REFUND,
                    title = "⚠️ $game 新增退款 +$deltaRefunds 份",
                    message = "今日累计退款 ${current.returnedUnits} 份，净销量 ${current.netUnits} 份",
                    timestampMillis = nowMillis
                )
            }
        } else {
            if (config.notifySales && current.grossUnits > 0) {
                alerts += AlertEvent(
                    id = "sale_${game}_${current.datePt}_${current.grossUnits}_$nowMillis",
                    type = AlertType.SALE,
                    title = "🌅 $game 新日首单 +${current.grossUnits} 份！",
                    message = "PT 新日期 (${current.datePt}) 已卖出 ${current.grossUnits} 份 (\$${formatUsd(current.grossRevenueUsd)})",
                    timestampMillis = nowMillis
                )
            }
            if (config.notifyRefunds && current.returnedUnits > 0) {
                alerts += AlertEvent(
                    id = "refund_${game}_${current.datePt}_${current.returnedUnits}_$nowMillis",
                    type = AlertType.REFUND,
                    title = "⚠️ $game 新日退款 +${current.returnedUnits} 份",
                    message = "PT 新日期 (${current.datePt}) 退款 ${current.returnedUnits} 份，净销量 ${current.netUnits} 份",
                    timestampMillis = nowMillis
                )
            }
        }

        return alerts
    }

    fun evaluateReviews(
        config: AppConfig,
        baselineSeeded: Boolean,
        seenIds: Set<String>,
        seenVerdicts: Map<String, Boolean> = emptyMap(),
        seenUpdated: Map<String, Long> = emptyMap(),
        summary: ReviewSummary,
        nowMillis: Long = System.currentTimeMillis(),
        gameLabel: String? = null
    ): ReviewEvaluation {
        val currentIds = summary.recentReviews.map { it.recommendationId }.toSet()
        val currentVerdicts = summary.recentReviews.associate { it.recommendationId to it.votedUp }
        val currentUpdated = summary.recentReviews.associate { it.recommendationId to it.timestampUpdated }

        if (!baselineSeeded) {
            return ReviewEvaluation(
                baselineSeeded = true,
                seenIds = currentIds,
                verdicts = currentVerdicts,
                updatedTimestamps = currentUpdated,
                alerts = emptyList()
            )
        }

        val updatedSeen = (seenIds + currentIds).takeLastSet(300)
        val mergedVerdicts = (seenVerdicts + currentVerdicts).takeLastMap(300)
        val mergedUpdated = (seenUpdated + currentUpdated).takeLastMap(300)

        if (!config.notifyReviews) {
            return ReviewEvaluation(
                baselineSeeded = true,
                seenIds = updatedSeen,
                verdicts = mergedVerdicts,
                updatedTimestamps = mergedUpdated,
                alerts = emptyList()
            )
        }

        val game = gameLabel?.ifBlank { null } ?: config.gameName.ifBlank { "App ${config.appId}" }
        val alerts = mutableListOf<AlertEvent>()

        val newReviews = summary.recentReviews
            .filter { it.recommendationId !in seenIds }
            .sortedBy { it.timestampCreated }

        for (review in newReviews) {
            val preview = review.reviewText
                .replace(Regex("\\s+"), " ")
                .trim()
                .let { if (it.length > 90) it.take(90) + "…" else it }
                .ifBlank { "（无文字内容）" }
            val tag = if (review.votedUp) "👍 收到新好评" else "👎 收到新差评"
            alerts += AlertEvent(
                id = "review_${review.recommendationId}",
                type = if (review.votedUp) AlertType.REVIEW_POSITIVE else AlertType.REVIEW_NEGATIVE,
                title = "$tag · $game",
                message = "游玩 ${review.playtimeHours}h (${review.language})：$preview",
                timestampMillis = nowMillis
            )
        }

        val existingReviews = summary.recentReviews.filter { it.recommendationId in seenIds }
        for (review in existingReviews) {
            val prevVerdict = seenVerdicts[review.recommendationId]
            val prevUpd = seenUpdated[review.recommendationId]
            val preview = review.reviewText
                .replace(Regex("\\s+"), " ")
                .trim()
                .let { if (it.length > 90) it.take(90) + "…" else it }
                .ifBlank { "（无文字内容）" }

            if (prevVerdict != null && prevVerdict != review.votedUp) {
                val flipLabel = if (review.votedUp) "差评→好评 🎉" else "好评→差评 ⚠️"
                alerts += AlertEvent(
                    id = "review_flip_${review.recommendationId}_${review.timestampUpdated}_$nowMillis",
                    type = if (review.votedUp) AlertType.REVIEW_POSITIVE else AlertType.REVIEW_NEGATIVE,
                    title = "🔄 玩家改评（$flipLabel）· $game",
                    message = "游玩 ${review.playtimeHours}h：$preview",
                    timestampMillis = nowMillis
                )
            } else if (prevUpd != null && prevUpd > 0L && review.timestampUpdated > prevUpd) {
                alerts += AlertEvent(
                    id = "review_edit_${review.recommendationId}_${review.timestampUpdated}",
                    type = if (review.votedUp) AlertType.REVIEW_POSITIVE else AlertType.REVIEW_NEGATIVE,
                    title = "✏️ 玩家更新了评测 · $game",
                    message = "游玩 ${review.playtimeHours}h：$preview",
                    timestampMillis = nowMillis
                )
            }
        }

        return ReviewEvaluation(
            baselineSeeded = true,
            seenIds = updatedSeen,
            verdicts = mergedVerdicts,
            updatedTimestamps = mergedUpdated,
            alerts = alerts
        )
    }

    fun evaluateDiscussions(
        config: AppConfig,
        baselineSeeded: Boolean,
        seenReplies: Map<String, Int>,
        topics: List<DiscussionTopic>,
        nowMillis: Long = System.currentTimeMillis(),
        gameLabel: String? = null
    ): DiscussionEvaluation {
        val currentMap = topics.associate { it.topicId to it.replyCount }
        if (!baselineSeeded) {
            return DiscussionEvaluation(
                baselineSeeded = true,
                seenReplies = currentMap,
                alerts = emptyList()
            )
        }

        val mergedMap = (seenReplies + currentMap).takeLastMap(150)
        if (!config.notifyDiscussions) {
            return DiscussionEvaluation(
                baselineSeeded = true,
                seenReplies = mergedMap,
                alerts = emptyList()
            )
        }

        val game = gameLabel?.ifBlank { null } ?: config.gameName.ifBlank { "App ${config.appId}" }
        val alerts = mutableListOf<AlertEvent>()

        for (topic in topics) {
            val prevCount = seenReplies[topic.topicId]
            if (prevCount == null) {
                alerts += AlertEvent(
                    id = "disc_new_${topic.topicId}",
                    type = AlertType.DISCUSSION,
                    title = "💬 社区新帖 · $game",
                    message = "${topic.title}（作者：${topic.author}）",
                    timestampMillis = nowMillis
                )
            } else if (topic.replyCount > prevCount) {
                val delta = topic.replyCount - prevCount
                alerts += AlertEvent(
                    id = "disc_rep_${topic.topicId}_${topic.replyCount}",
                    type = AlertType.DISCUSSION,
                    title = "💬 社区帖子新回复 +$delta · $game",
                    message = "${topic.title}（当前共 ${topic.replyCount} 条回复）",
                    timestampMillis = nowMillis
                )
            }
        }

        return DiscussionEvaluation(
            baselineSeeded = true,
            seenReplies = mergedMap,
            alerts = alerts
        )
    }

    fun evaluateMilestones(
        config: AppConfig,
        gameLabel: String?,
        achieved: Set<String>,
        totalNetUnits: Int,
        estTakeCny: Double,
        totalReviews: Int,
        nowMillis: Long = System.currentTimeMillis()
    ): MilestoneEvaluation {
        val game = gameLabel?.ifBlank { null } ?: config.gameName.ifBlank { "App ${config.appId}" }
        val isSeeded = MILESTONE_SEEDED_SENTINEL in achieved

        val checks = buildList {
            listOf(10, 50, 100, 500, 1000, 5000).forEach { u ->
                add(Triple("units_$u", totalNetUnits >= u, "累计净销量突破 $u 份！"))
            }
            listOf(10, 50, 100, 500).forEach { r ->
                val extra = if (r == 10) "（已解锁 Steam 商店评分显示）" else ""
                add(Triple("reviews_$r", totalReviews >= r, "商店评测数达到 $r 条$extra！"))
            }
            if (config.targetUnits > 0) {
                add(Triple("target_units_${config.targetUnits}", totalNetUnits >= config.targetUnits, "达成自定义销量目标 ${config.targetUnits} 份！"))
            }
            if (config.targetRevenueCny > 0.0) {
                add(Triple("target_rev_${config.targetRevenueCny.toInt()}", estTakeCny >= config.targetRevenueCny, "达成回本/收入目标 ¥${config.targetRevenueCny.toInt()}！"))
            }
            if (config.targetReviews > 0) {
                add(Triple("target_revw_${config.targetReviews}", totalReviews >= config.targetReviews, "达成自定义评测目标 ${config.targetReviews} 条！"))
            }
        }

        val nextAchieved = achieved.toMutableSet().apply { add(MILESTONE_SEEDED_SENTINEL) }
        val alerts = mutableListOf<AlertEvent>()

        for ((key, reached, desc) in checks) {
            if (reached && key !in nextAchieved) {
                nextAchieved.add(key)
                if (isSeeded && config.notifyMilestones) {
                    alerts += AlertEvent(
                        id = "milestone_${game}_$key",
                        type = AlertType.MILESTONE,
                        title = "🏆 $game 达成新里程碑！",
                        message = desc,
                        timestampMillis = nowMillis
                    )
                }
            }
        }

        return MilestoneEvaluation(achieved = nextAchieved, alerts = alerts)
    }

    fun evaluateFinancialHistory(
        config: AppConfig,
        baselineSeeded: Boolean,
        prevHistory: List<DailySalesRecord>,
        newHistory: List<DailySalesRecord>,
        portalSales: PortalSalesSnapshot?,
        nowMillis: Long = System.currentTimeMillis(),
        gameLabel: String? = null
    ): List<AlertEvent> {
        if (!baselineSeeded || newHistory.isEmpty()) {
            return emptyList()
        }

        val prevByDate = prevHistory.associateBy { it.date }
        val game = gameLabel?.ifBlank { null } ?: config.gameName.ifBlank { "App ${config.appId}" }
        val alerts = mutableListOf<AlertEvent>()

        for (newRec in newHistory.take(3)) {
            val prevRec = prevByDate[newRec.date]
            val prevGross = prevRec?.grossUnits ?: 0
            val prevRet = prevRec?.returnedUnits ?: 0

            val deltaGross = newRec.grossUnits - prevGross
            val alreadyInPortalSales = portalSales != null &&
                portalSales.datePt == newRec.date &&
                portalSales.grossUnits >= newRec.grossUnits

            if (config.notifySales && deltaGross > 0 && !alreadyInPortalSales) {
                val deltaRev = kotlin.math.max(
                    0.0,
                    newRec.grossRevenueUsd - (prevRec?.grossRevenueUsd ?: 0.0)
                )
                alerts += AlertEvent(
                    id = "fin_sale_${game}_${newRec.date}_${newRec.grossUnits}_$nowMillis",
                    type = AlertType.SALE,
                    title = "🎉 $game 财务同步新增销量 +$deltaGross 份！",
                    message = "${newRec.date} 累计售出 ${newRec.grossUnits} 份 (+\$${formatUsd(deltaRev)}，净售 ${newRec.netUnits} 份)",
                    timestampMillis = nowMillis
                )
            }

            val deltaRefunds = newRec.returnedUnits - prevRet
            val alreadyInPortalRefunds = portalSales != null &&
                portalSales.datePt == newRec.date &&
                portalSales.returnedUnits >= newRec.returnedUnits

            if (config.notifyRefunds && deltaRefunds > 0 && !alreadyInPortalRefunds) {
                alerts += AlertEvent(
                    id = "fin_refund_${game}_${newRec.date}_${newRec.returnedUnits}_$nowMillis",
                    type = AlertType.REFUND,
                    title = "⚠️ $game 财务同步新增退款 +$deltaRefunds 份",
                    message = "${newRec.date} 累计退款 ${newRec.returnedUnits} 份，净销量 ${newRec.netUnits} 份",
                    timestampMillis = nowMillis
                )
            }
        }

        return alerts
    }

    fun evaluateWishlists(
        config: AppConfig,
        gameLabel: String?,
        prev: List<WishlistDayRecord>,
        next: List<WishlistDayRecord>,
        nowMillis: Long = System.currentTimeMillis()
    ): List<AlertEvent> {
        if (!config.notifyWishlist || prev.isEmpty() || next.isEmpty()) {
            return emptyList()
        }

        val game = gameLabel?.ifBlank { null } ?: config.gameName.ifBlank { "App ${config.appId}" }
        val prevByDate = prev.associateBy { it.date }
        val latest = next.first()
        val prevAdds = prevByDate[latest.date]?.adds ?: 0
        val delta = latest.adds - prevAdds
        if (delta <= 0) return emptyList()

        return listOf(
            AlertEvent(
                id = "wishlist_${game}_${latest.date}_${latest.adds}_$nowMillis",
                type = AlertType.WISHLIST,
                title = "⭐ $game 愿望单新增 +$delta",
                message = "${latest.date} 累计愿望单 +${latest.adds}（转化购买 ${latest.purchases} · 取消 ${latest.deletes}）",
                timestampMillis = nowMillis
            )
        )
    }

    fun evaluateCcu(
        config: AppConfig,
        prevCcu: CcuSnapshot?,
        newPlayers: Int,
        nowMillis: Long = System.currentTimeMillis(),
        gameLabel: String? = null
    ): Pair<CcuSnapshot, List<AlertEvent>> {
        if (prevCcu == null) {
            val initial = CcuSnapshot(
                currentPlayers = newPlayers,
                peakPlayers = newPlayers,
                fetchedAtMillis = nowMillis
            )
            return initial to emptyList()
        }

        val newPeak = maxOf(prevCcu.peakPlayers, newPlayers)
        val updated = CcuSnapshot(
            currentPlayers = newPlayers,
            peakPlayers = newPeak,
            fetchedAtMillis = nowMillis
        )

        if (!config.notifyCcu) {
            return updated to emptyList()
        }

        val game = gameLabel?.ifBlank { null } ?: config.gameName.ifBlank { "App ${config.appId}" }
        val alerts = mutableListOf<AlertEvent>()

        if (newPlayers > prevCcu.peakPlayers && prevCcu.peakPlayers > 0) {
            alerts += AlertEvent(
                id = "ccu_peak_${game}_${newPlayers}_$nowMillis",
                type = AlertType.CCU_PEAK,
                title = "🔥 $game 同时在线破新高！",
                message = "当前同时在线 $newPlayers 人（此前峰值 ${prevCcu.peakPlayers} 人）",
                timestampMillis = nowMillis
            )
        } else {
            val delta = newPlayers - prevCcu.currentPlayers
            val threshold = config.ccuSpikeThreshold.coerceAtLeast(1)
            if (delta >= threshold) {
                alerts += AlertEvent(
                    id = "ccu_spike_${game}_${newPlayers}_$nowMillis",
                    type = AlertType.CCU_SPIKE,
                    title = "📈 $game 在线人数突增 +$delta",
                    message = "当前在线 $newPlayers 人（较上次 ${prevCcu.currentPlayers} 人上升）",
                    timestampMillis = nowMillis
                )
            }
        }

        return updated to alerts
    }

    private fun Set<String>.takeLastSet(limit: Int): Set<String> {
        if (size <= limit) return this
        return toList().takeLast(limit).toSet()
    }

    private fun <V> Map<String, V>.takeLastMap(limit: Int): Map<String, V> {
        if (size <= limit) return this
        return entries.toList().takeLast(limit).associate { it.key to it.value }
    }

    private fun formatUsd(amount: Double): String = String.format(Locale.US, "%.2f", amount)
}
