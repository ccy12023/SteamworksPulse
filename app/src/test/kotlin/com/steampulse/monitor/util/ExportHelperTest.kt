package com.steampulse.monitor.util

import com.steampulse.monitor.data.model.DailySalesRecord
import com.steampulse.monitor.data.model.WishlistDayRecord
import org.junit.Assert.assertTrue
import org.junit.Test

class ExportHelperTest {

    @Test
    fun buildSalesCsv_startsWithBomAndFormatsColumns() {
        val records = listOf(
            DailySalesRecord("2026-12-06", 3, 1, 2, 18.0, 12.0, mapOf("CN" to 2))
        )
        val csv = ExportHelper.buildSalesCsv("示例游戏", records, usdToCnyRate = 7.25, steamCutPercent = 30)
        assertTrue(csv.startsWith("\uFEFF"))
        assertTrue(csv.contains("\"示例游戏\",\"2026-12-06\",3,1,2,18.00,12.00,8.40,60.90,\"CN:2\""))
    }

    @Test
    fun buildWishlistCsv_formatsNetAndOsColumns() {
        val records = listOf(
            WishlistDayRecord("2026-12-06", adds = 6, deletes = 1, purchases = 1, gifts = 0, addsWindows = 4, addsMac = 1, addsLinux = 1, topCountries = mapOf("DE" to 3))
        )
        val csv = ExportHelper.buildWishlistCsv("示例游戏", records)
        assertTrue(csv.startsWith("\uFEFF"))
        assertTrue(csv.contains("\"示例游戏\",\"2026-12-06\",6,1,5,1,0,4,1,1,\"DE:3\""))
    }
}
