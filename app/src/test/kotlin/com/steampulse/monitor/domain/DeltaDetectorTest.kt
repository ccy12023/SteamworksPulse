package com.steampulse.monitor.domain

import com.steampulse.monitor.data.model.AlertType
import com.steampulse.monitor.data.model.AppConfig
import com.steampulse.monitor.data.model.CcuSnapshot
import com.steampulse.monitor.data.model.DailySalesRecord
import com.steampulse.monitor.data.model.DiscussionTopic
import com.steampulse.monitor.data.model.PortalSalesSnapshot
import com.steampulse.monitor.data.model.ReviewItem
import com.steampulse.monitor.data.model.ReviewSummary
import com.steampulse.monitor.data.model.WishlistDayRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeltaDetectorTest {

    private val baseConfig = AppConfig(
        appId = 480L,
        gameName = "Spacewar",
        notifySales = true,
        notifyRefunds = true,
        notifyReviews = true,
        notifyCcu = true,
        ccuSpikeThreshold = 10
    )

    @Test
    fun evaluatePortalSales_suppressesFirstBaseline() {
        val current = PortalSalesSnapshot("2026-12-06", 10, 1, 9, 100.0, 70.0, "CSV", 1000L)
        val alerts = DeltaDetector.evaluatePortalSales(baseConfig, null, current, 1000L)
        assertTrue(alerts.isEmpty())
    }

    @Test
    fun evaluatePortalSales_detectsSameDaySalesAndRefundDelta() {
        val prev = PortalSalesSnapshot("2026-12-06", 10, 1, 9, 100.0, 70.0, "CSV", 1000L)
        val curr = PortalSalesSnapshot("2026-12-06", 13, 2, 11, 145.0, 101.5, "CSV", 2000L)

        val alerts = DeltaDetector.evaluatePortalSales(baseConfig, prev, curr, 2000L)
        assertEquals(2, alerts.size)
        assertEquals(AlertType.SALE, alerts[0].type)
        assertTrue(alerts[0].title.contains("+3"))
        assertEquals(AlertType.REFUND, alerts[1].type)
        assertTrue(alerts[1].title.contains("+1"))
    }

    @Test
    fun evaluatePortalSales_detectsNewPacificDayOpeningSale() {
        val prev = PortalSalesSnapshot("2026-12-05", 50, 2, 48, 500.0, 350.0, "CSV", 1000L)
        val curr = PortalSalesSnapshot("2026-12-06", 2, 0, 2, 29.98, 20.99, "CSV", 2000L)

        val alerts = DeltaDetector.evaluatePortalSales(baseConfig, prev, curr, 2000L)
        assertEquals(1, alerts.size)
        assertEquals(AlertType.SALE, alerts[0].type)
        assertTrue(alerts[0].title.contains("+2"))
    }

    @Test
    fun evaluateReviews_seedsSilentlyEvenFromZeroThenAlertsFirstReview() {
        val emptyInitial = ReviewSummary(0, 0, 0, "No user reviews", emptyList(), 1000L)
        val eval1 = DeltaDetector.evaluateReviews(
            config = baseConfig,
            baselineSeeded = false,
            seenIds = emptySet(),
            summary = emptyInitial,
            nowMillis = 1000L
        )
        assertTrue(eval1.baselineSeeded)
        assertTrue(eval1.alerts.isEmpty())
        assertTrue(eval1.seenIds.isEmpty())

        val r1 = ReviewItem("101", true, "schinese", "很好玩", 4.5, 1500L)
        val next1 = ReviewSummary(1, 0, 1, "Positive", listOf(r1), 2000L)
        val eval2 = DeltaDetector.evaluateReviews(
            config = baseConfig,
            baselineSeeded = eval1.baselineSeeded,
            seenIds = eval1.seenIds,
            summary = next1,
            nowMillis = 2000L
        )
        assertEquals(setOf("101"), eval2.seenIds)
        assertEquals(1, eval2.alerts.size)
        assertEquals(AlertType.REVIEW_POSITIVE, eval2.alerts[0].type)

        val r2 = ReviewItem("102", false, "english", "Crash on launch", 0.3, 2500L)
        val next2 = ReviewSummary(1, 1, 2, "Mixed", listOf(r2, r1), 3000L)
        val eval3 = DeltaDetector.evaluateReviews(
            config = baseConfig,
            baselineSeeded = eval2.baselineSeeded,
            seenIds = eval2.seenIds,
            summary = next2,
            nowMillis = 3000L
        )
        assertEquals(setOf("101", "102"), eval3.seenIds)
        assertEquals(1, eval3.alerts.size)
        assertEquals(AlertType.REVIEW_NEGATIVE, eval3.alerts[0].type)
        assertTrue(eval3.alerts[0].message.contains("Crash on launch"))
    }

    @Test
    fun evaluateFinancialHistory_alertsNewSalesAndRefundsAndDedupsPortal() {
        val prev = listOf(DailySalesRecord("2026-12-05", 2, 0, 2, 12.0, 11.37))
        val newToday = listOf(
            DailySalesRecord("2026-12-06", 3, 1, 2, 18.0, 12.0),
            DailySalesRecord("2026-12-05", 2, 0, 2, 12.0, 11.37)
        )

        val baselineSkipped = DeltaDetector.evaluateFinancialHistory(
            config = baseConfig,
            baselineSeeded = false,
            prevHistory = prev,
            newHistory = newToday,
            portalSales = null,
            nowMillis = 1000L
        )
        assertTrue(baselineSkipped.isEmpty())

        val alerts = DeltaDetector.evaluateFinancialHistory(
            config = baseConfig,
            baselineSeeded = true,
            prevHistory = prev,
            newHistory = newToday,
            portalSales = PortalSalesSnapshot("2026-12-06", 0, 0, 0, 0.0, 0.0, "HTML", 500L),
            nowMillis = 2000L
        )
        assertEquals(2, alerts.size)
        assertEquals(AlertType.SALE, alerts[0].type)
        assertTrue(alerts[0].title.contains("+3"))
        assertEquals(AlertType.REFUND, alerts[1].type)
        assertTrue(alerts[1].title.contains("+1"))

        val deduped = DeltaDetector.evaluateFinancialHistory(
            config = baseConfig,
            baselineSeeded = true,
            prevHistory = prev,
            newHistory = newToday,
            portalSales = PortalSalesSnapshot("2026-12-06", 3, 1, 2, 18.0, 12.0, "CSV", 500L),
            nowMillis = 3000L
        )
        assertTrue(deduped.isEmpty())
    }

    @Test
    fun evaluateCcu_emitsPeakAndSpikeAlertsAfterBaseline() {
        val (snap1, alerts1) = DeltaDetector.evaluateCcu(baseConfig, null, 20, 1000L)
        assertTrue(alerts1.isEmpty())
        assertEquals(20, snap1.peakPlayers)

        val (snap2, alerts2) = DeltaDetector.evaluateCcu(baseConfig, snap1, 25, 2000L)
        assertEquals(25, snap2.peakPlayers)
        assertEquals(1, alerts2.size)
        assertEquals(AlertType.CCU_PEAK, alerts2[0].type)

        val snapLower = CcuSnapshot(currentPlayers = 10, peakPlayers = 25, fetchedAtMillis = 3000L)
        val (snap3, alerts3) = DeltaDetector.evaluateCcu(baseConfig, snapLower, 22, 4000L)
        assertEquals(25, snap3.peakPlayers)
        assertEquals(1, alerts3.size)
        assertEquals(AlertType.CCU_SPIKE, alerts3[0].type)
    }

    @Test
    fun evaluateWishlists_emitsAlertWithCustomGameLabelWhenAddsIncrease() {
        val prev = listOf(WishlistDayRecord("2026-12-07", adds = 10, deletes = 1, purchases = 1, gifts = 0))
        val next = listOf(WishlistDayRecord("2026-12-07", adds = 15, deletes = 1, purchases = 2, gifts = 0))

        val alerts = DeltaDetector.evaluateWishlists(
            config = baseConfig,
            gameLabel = "示例游戏 Demo",
            prev = prev,
            next = next,
            nowMillis = 5000L
        )
        assertEquals(1, alerts.size)
        assertEquals(AlertType.WISHLIST, alerts[0].type)
        assertTrue(alerts[0].title.contains("示例游戏 Demo"))
        assertTrue(alerts[0].title.contains("+5"))
    }

    @Test
    fun evaluateReviews_detectsVerdictFlipAndEditTimestamp() {
        val r1 = ReviewItem("101", false, "schinese", "卡顿", 1.0, 1000L, timestampUpdated = 1000L)
        val initial = ReviewSummary(0, 1, 1, "1 user reviews", listOf(r1), 1000L)
        val eval1 = DeltaDetector.evaluateReviews(
            config = baseConfig,
            baselineSeeded = false,
            seenIds = emptySet(),
            summary = initial,
            nowMillis = 1000L
        )
        assertTrue(eval1.alerts.isEmpty())

        val r1Flipped = r1.copy(votedUp = true, reviewText = "更新后流畅了", timestampUpdated = 2000L)
        val next = ReviewSummary(1, 0, 1, "1 user reviews", listOf(r1Flipped), 2000L)
        val eval2 = DeltaDetector.evaluateReviews(
            config = baseConfig,
            baselineSeeded = eval1.baselineSeeded,
            seenIds = eval1.seenIds,
            seenVerdicts = eval1.verdicts,
            seenUpdated = eval1.updatedTimestamps,
            summary = next,
            nowMillis = 2000L
        )
        assertEquals(1, eval2.alerts.size)
        assertEquals(AlertType.REVIEW_POSITIVE, eval2.alerts[0].type)
        assertTrue(eval2.alerts[0].title.contains("改评"))
    }

    @Test
    fun evaluateDiscussions_seedsThenAlertsNewTopicAndReplyDelta() {
        val t1 = DiscussionTopic("1", "Welcome", "Dev", 2, 1000L, "https://steamcommunity.com/app/480/discussions/0/1/")
        val eval1 = DeltaDetector.evaluateDiscussions(baseConfig, false, emptyMap(), listOf(t1), 1000L)
        assertTrue(eval1.baselineSeeded)
        assertTrue(eval1.alerts.isEmpty())

        val t1Updated = t1.copy(replyCount = 4)
        val t2 = DiscussionTopic("2", "Found a bug", "Player", 0, 2000L, "https://steamcommunity.com/app/480/discussions/0/2/")
        val eval2 = DeltaDetector.evaluateDiscussions(baseConfig, true, eval1.seenReplies, listOf(t2, t1Updated), 2000L)
        assertEquals(2, eval2.alerts.size)
        assertEquals(AlertType.DISCUSSION, eval2.alerts[0].type)
        assertTrue(eval2.alerts[0].title.contains("新帖"))
        assertTrue(eval2.alerts[1].title.contains("新回复 +2"))
    }

    @Test
    fun evaluateMilestones_seedsSilentlyThenAlertsNewlyCrossedTarget() {
        val eval1 = DeltaDetector.evaluateMilestones(
            config = baseConfig.copy(targetUnits = 50, targetReviews = 10),
            gameLabel = "Spacewar",
            achieved = emptySet(),
            totalNetUnits = 15,
            estTakeCny = 500.0,
            totalReviews = 1,
            nowMillis = 1000L
        )
        assertTrue(eval1.alerts.isEmpty())
        assertTrue(eval1.achieved.contains("units_10"))

        val eval2 = DeltaDetector.evaluateMilestones(
            config = baseConfig.copy(targetUnits = 50, targetReviews = 10),
            gameLabel = "Spacewar",
            achieved = eval1.achieved,
            totalNetUnits = 55,
            estTakeCny = 2000.0,
            totalReviews = 10,
            nowMillis = 2000L
        )
        assertTrue(eval2.alerts.any { it.type == AlertType.MILESTONE && it.message.contains("50 份") })
        assertTrue(eval2.alerts.any { it.type == AlertType.MILESTONE && it.message.contains("10 条") })
    }
}
