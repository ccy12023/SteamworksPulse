package com.steampulse.monitor.data.network

import org.junit.Assert.assertEquals
import org.junit.Test

class SteamFinancialApiTest {

    private val api = SteamFinancialApi()

    @Test
    fun parseChangedDatesJson_parsesDatesAndHighwatermark() {
        val raw = """
            {
              "response": {
                "dates": ["2026/12/04", "2026/12/05", "2026/12/06"],
                "result_highwatermark": "1841518117865"
              }
            }
        """.trimIndent()

        val resp = api.parseChangedDatesJson(raw)
        assertEquals(listOf("2026/12/04", "2026/12/05", "2026/12/06"), resp.dates)
        assertEquals("1841518117865", resp.resultHighwatermark)
    }

    @Test
    fun parseAndAggregateDetailedSales_sumsMetricsAndFiltersAppId() {
        val raw = """
            {
              "response": {
                "results": [
                  {
                    "date": "2026-12-05",
                    "primary_appid": "480",
                    "country_code": "CN",
                    "gross_units_sold": "12",
                    "gross_units_returned": "1",
                    "gross_sales_usd": "100.00",
                    "net_sales_usd": "70.00"
                  },
                  {
                    "date": "2026-12-05",
                    "primary_appid": "480",
                    "country_code": "US",
                    "gross_units_sold": "5",
                    "gross_units_returned": "0",
                    "gross_sales_usd": "74.95",
                    "net_sales_usd": "52.47"
                  },
                  {
                    "date": "2026-12-05",
                    "primary_appid": "999",
                    "country_code": "JP",
                    "gross_units_sold": "99",
                    "gross_units_returned": "0",
                    "gross_sales_usd": "999.00",
                    "net_sales_usd": "699.00"
                  }
                ],
                "max_id": "300"
              }
            }
        """.trimIndent()

        val page = api.parseDetailedSalesPageJson(raw)
        assertEquals("300", page.maxId)
        assertEquals(3, page.records.size)

        val agg = api.aggregateDailySales("2026/12/05", page.records, appIdFilter = 480L)
        assertEquals("2026-12-05", agg.date)
        assertEquals(17, agg.grossUnits)
        assertEquals(1, agg.returnedUnits)
        assertEquals(16, agg.netUnits)
        assertEquals(174.95, agg.grossRevenueUsd, 0.01)
        assertEquals(122.47, agg.netRevenueUsd, 0.01)
        assertEquals(mapOf("CN" to 11, "US" to 5), agg.topCountries)
    }

    @Test
    fun parseAndAggregateDetailedSales_negativeReturnedUnitsSubtractsFromNet() {
        val raw = """
            {
              "response": {
                "results": [
                  {
                    "date": "2026-12-06",
                    "primary_appid": "480",
                    "country_code": "CN",
                    "gross_units_sold": "10",
                    "gross_units_returned": "-2",
                    "net_units_sold": "8",
                    "gross_sales_usd": "100.00",
                    "net_sales_usd": "80.00"
                  },
                  {
                    "date": "2026-12-06",
                    "primary_appid": "480",
                    "country_code": "CN",
                    "gross_units_sold": "0",
                    "gross_units_returned": "-1",
                    "net_units_sold": "-1",
                    "gross_sales_usd": "0.00",
                    "net_sales_usd": "-10.00"
                  },
                  {
                    "date": "2026-12-06",
                    "primary_appid": "480",
                    "country_code": "RU",
                    "gross_units_sold": "0",
                    "gross_units_returned": "-1",
                    "gross_sales_usd": "0.00",
                    "net_sales_usd": "-5.00"
                  }
                ],
                "max_id": "400"
              }
            }
        """.trimIndent()

        val page = api.parseDetailedSalesPageJson(raw)
        val agg = api.aggregateDailySales("2026-12-06", page.records, appIdFilter = 480L)

        assertEquals(10, agg.grossUnits)
        assertEquals(4, agg.returnedUnits)
        assertEquals(6, agg.netUnits)
        assertEquals(100.00, agg.grossRevenueUsd, 0.01)
        assertEquals(65.00, agg.netRevenueUsd, 0.01)
        // CN = 8 - 1 = 7; RU = -1 (excluded from positive top countries)
        assertEquals(mapOf("CN" to 7), agg.topCountries)
    }

    @Test
    fun aggregateDailySales_handlesBothPositiveAndNegativeReturnedSignsIdentically() {
        val posRow = DetailedSaleRow("2026-12-06", 480L, "US", 10, 2, null, 100.0, 80.0)
        val negRow = DetailedSaleRow("2026-12-06", 480L, "US", 10, -2, null, 100.0, 80.0)

        val aggPos = api.aggregateDailySales("2026-12-06", listOf(posRow), 480L)
        val aggNeg = api.aggregateDailySales("2026-12-06", listOf(negRow), 480L)

        assertEquals(aggPos, aggNeg)
        assertEquals(2, aggPos.returnedUnits)
        assertEquals(8, aggPos.netUnits)
    }

    @Test
    fun parseWishlistJson_parsesSummaryOsAndCountries() {
        val raw = """
            {
              "response": {
                "appid": 480,
                "date": "2026-12-06",
                "wishlist_summary": {
                  "wishlist_adds": 30,
                  "wishlist_deletes": 5,
                  "wishlist_purchases": 4,
                  "wishlist_gifts": 1,
                  "wishlist_adds_windows": 25,
                  "wishlist_adds_mac": 2,
                  "wishlist_adds_linux": 3
                },
                "country_summary": [
                  {
                    "country_code": "CN",
                    "summary_actions": { "wishlist_adds": 18 }
                  },
                  {
                    "country_code": "US",
                    "summary_actions": { "wishlist_adds": 7 }
                  }
                ],
                "app_min_date": "2026-11-01"
              }
            }
        """.trimIndent()

        val res = api.parseWishlistResponse(raw, "2026-12-06")
        assertEquals("2026-11-01", res.appMinDate)
        val rec = res.record!!
        assertEquals("2026-12-06", rec.date)
        assertEquals(30, rec.adds)
        assertEquals(5, rec.deletes)
        assertEquals(4, rec.purchases)
        assertEquals(1, rec.gifts)
        assertEquals(25, rec.addsWindows)
        assertEquals(2, rec.addsMac)
        assertEquals(3, rec.addsLinux)
        assertEquals(mapOf("CN" to 18, "US" to 7), rec.topCountries)
    }
}
