package com.steampulse.monitor.data.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SteamPublicApiTest {

    private val api = SteamPublicApi()

    @Test
    fun parseReviewsJson_handlesNewIUserReviewsServiceZeroReviews() {
        val raw = """
            {
              "response": {
                "query_summary": {
                  "num_reviews": 0,
                  "review_score": 0,
                  "review_score_desc": "No user reviews",
                  "total_positive": 0,
                  "total_negative": 0,
                  "total_reviews": 0
                },
                "cursor": "*",
                "day_range_used": 0,
                "total_matching": 0
              }
            }
        """.trimIndent()

        val summary = api.parseReviewsJson(raw, 1000L)
        assertEquals(0, summary.totalReviews)
        assertEquals("No user reviews", summary.reviewScoreDesc)
        assertTrue(summary.recentReviews.isEmpty())
    }

    @Test
    fun parseReviewsJson_handlesNewIUserReviewsServicePopulatedReviews() {
        val raw = """
            {
              "response": {
                "query_summary": {
                  "num_reviews": 1,
                  "review_score": 8,
                  "review_score_desc": "Very Positive",
                  "total_positive": 120,
                  "total_negative": 8,
                  "total_reviews": 128
                },
                "reviews": [
                  {
                    "recommendationid": "99887766",
                    "author": {
                      "playtime_forever": 150
                    },
                    "language": "schinese",
                    "review": "太好玩了",
                    "timestamp_created": 1796540000,
                    "voted_up": true
                  }
                ]
              }
            }
        """.trimIndent()

        val summary = api.parseReviewsJson(raw, 2000L)
        assertEquals(128, summary.totalReviews)
        assertEquals(120, summary.totalPositive)
        assertEquals(1, summary.recentReviews.size)
        assertEquals("99887766", summary.recentReviews[0].recommendationId)
        assertEquals(2.5, summary.recentReviews[0].playtimeHours, 0.01)
        assertTrue(summary.recentReviews[0].votedUp)
    }

    @Test
    fun parseReviewsJson_parsesChineseReviewWithMetadataFlags() {
        val raw = """
            {
              "response": {
                "query_summary": {
                  "num_reviews": 1,
                  "review_score": 0,
                  "review_score_desc": "1 user reviews",
                  "total_positive": 1,
                  "total_negative": 0,
                  "total_reviews": 1
                },
                "reviews": [
                  {
                    "recommendationid": "242912846",
                    "author": { "playtime_forever": 130 },
                    "language": "schinese",
                    "review": "自动化看起来挺复杂的，但是教程比较详细",
                    "timestamp_created": 1796216200,
                    "voted_up": true,
                    "votes_up": 3,
                    "steam_purchase": true,
                    "written_during_early_access": true,
                    "refunded": false
                  }
                ]
              }
            }
        """.trimIndent()

        val summary = api.parseReviewsJson(raw, 3000L)
        assertEquals(1, summary.totalReviews)
        assertEquals("1 user reviews", summary.reviewScoreDesc)
        val r = summary.recentReviews[0]
        assertEquals("242912846", r.recommendationId)
        assertEquals("schinese", r.language)
        assertEquals(true, r.steamPurchase)
        assertEquals(false, r.refunded)
        assertEquals(true, r.earlyAccess)
        assertEquals(3, r.votesUp)
    }
}
