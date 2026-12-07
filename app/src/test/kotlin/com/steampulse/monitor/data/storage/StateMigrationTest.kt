package com.steampulse.monitor.data.storage

import com.steampulse.monitor.data.model.AppConfig
import com.steampulse.monitor.data.model.CcuSnapshot
import com.steampulse.monitor.data.model.DailySalesRecord
import com.steampulse.monitor.data.model.MonitorState
import com.steampulse.monitor.data.model.PortalSalesSnapshot
import com.steampulse.monitor.data.model.PortalSessionStatus
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StateMigrationTest {

    @Test
    fun migrateState_preservesLegacyV1ConfigAndTelemetryIntoMultiGameMap() {
        val legacyJson = """
            {
              "config": {
                "appId": 480,
                "gameName": "示例游戏",
                "portalPollMinutes": 20,
                "publicPollMinutes": 5
              },
              "monitoringEnabled": true,
              "portalStatus": "ACTIVE",
              "latestPortalSales": {
                "datePt": "2026-12-06",
                "grossUnits": 2,
                "returnedUnits": 0,
                "netUnits": 2,
                "grossRevenueUsd": 12.0,
                "netRevenueUsd": 11.37,
                "source": "HTML_TODAY",
                "fetchedAtMillis": 1000
              },
              "latestCcu": {
                "currentPlayers": 1,
                "peakPlayers": 2,
                "fetchedAtMillis": 1000
              },
              "dailyHistory": [
                {
                  "date": "2026-12-05",
                  "grossUnits": 2,
                  "returnedUnits": -1,
                  "netUnits": 3,
                  "grossRevenueUsd": 12.0,
                  "netRevenueUsd": 6.0
                }
              ]
            }
        """.trimIndent()

        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val decoded = json.decodeFromString<MonitorState>(legacyJson)
        val migrated = StateRepository.migrateState(decoded)

        assertEquals(1, migrated.config.games.size)
        assertEquals(480L, migrated.config.games[0].appId)
        assertEquals("示例游戏", migrated.config.games[0].gameName)

        val telemetry = migrated.gameTelemetry[480L]
        assertNotNull(telemetry)
        assertEquals(PortalSessionStatus.ACTIVE, telemetry!!.portalStatus)
        assertEquals(2, telemetry.portalSales?.grossUnits)
        assertEquals(2, telemetry.ccu?.peakPlayers)
        assertEquals(1, telemetry.dailyHistory.size)
        assertEquals(1, telemetry.dailyHistory[0].returnedUnits)
        assertEquals(1, telemetry.dailyHistory[0].netUnits)
        assertTrue(migrated.financialBaselineSeeded)
    }
}
