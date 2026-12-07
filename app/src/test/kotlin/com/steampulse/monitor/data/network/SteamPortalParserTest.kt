package com.steampulse.monitor.data.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SteamPortalParserTest {

    @Test
    fun isLoginPage_detectsLoginUrlsAndForms() {
        assertTrue(
            SteamPortalParser.isLoginPage(
                "https://partner.steampowered.com/login/?goto=%2F",
                "<html></html>"
            )
        )
        assertTrue(
            SteamPortalParser.isLoginPage(
                "https://partner.steampowered.com/app/details/480/",
                "<div class=\"new_login_page\">Sign in</div>"
            )
        )
        assertFalse(
            SteamPortalParser.isLoginPage(
                "https://partner.steampowered.com/app/details/480/",
                "<table><tr><th>Gross Units Sold</th></tr><tr><td>12</td></tr></table>"
            )
        )
    }

    @Test
    fun findCsvExportUrl_extractsAndUnescapesLink() {
        val html = """
            <html><body>
              <div class="actions">
                <a href="/report_csv.php?params=query%3Dapp&amp;dateStart=2026-12-06">view as .csv</a>
              </div>
            </body></html>
        """.trimIndent()
        val url = SteamPortalParser.findCsvExportUrl(
            html,
            "https://partner.steampowered.com/app/details/480/"
        )
        assertEquals(
            "https://partner.steampowered.com/report_csv.php?params=query%3Dapp&dateStart=2026-12-06",
            url
        )
    }

    @Test
    fun parseCsvReport_parsesPreambleAndQuotedMoney() {
        val csv = """
            "Steamworks Sales Report"
            "Date Range: 2026-12-06 to 2026-12-06"
            Date,AppID,Game,Gross Units Sold,Chargebacks/Returns,Net Units Sold,Gross Steam Sales (USD),Net Steam Sales (USD)
            2026-12-06,480,"Test Game",15,-2,13,"$1,234.50","$864.15"
            2026-12-06,480,"Test Game",5,0,5,"$50.00","$35.00"
            2026-12-05,480,"Test Game",99,0,99,"$990.00","$693.00"
            Total,,,20,-2,18,"$1,284.50","$899.15"
        """.trimIndent()

        val snapshot = SteamPortalParser.parseCsvReport(
            csvText = csv,
            targetDatePt = "2026-12-06",
            appId = 480L,
            nowMillis = 123456L
        )
        assertNotNull(snapshot)
        assertEquals("2026-12-06", snapshot!!.datePt)
        assertEquals(20, snapshot.grossUnits)
        assertEquals(2, snapshot.returnedUnits)
        assertEquals(18, snapshot.netUnits)
        assertEquals(1284.50, snapshot.grossRevenueUsd, 0.01)
        assertEquals(899.15, snapshot.netRevenueUsd, 0.01)
        assertEquals("CSV", snapshot.source)
    }

    @Test
    fun parseHtmlSummary_extractsTotalRowFromTable() {
        val html = """
            <html><body>
              <table>
                <thead>
                  <tr>
                    <th>Package</th>
                    <th>Gross Units Sold</th>
                    <th>Chargebacks/Returns</th>
                    <th>Net Units Sold</th>
                    <th>Gross Steam Sales</th>
                    <th>Net Steam Sales</th>
                  </tr>
                </thead>
                <tbody>
                  <tr>
                    <td>Standard Edition</td>
                    <td>8</td>
                    <td>1</td>
                    <td>7</td>
                    <td>${'$'}119.92</td>
                    <td>${'$'}83.94</td>
                  </tr>
                  <tr>
                    <td>Total</td>
                    <td>8</td>
                    <td>1</td>
                    <td>7</td>
                    <td>${'$'}119.92</td>
                    <td>${'$'}83.94</td>
                  </tr>
                </tbody>
              </table>
            </body></html>
        """.trimIndent()

        val snapshot = SteamPortalParser.parseHtmlSummary(html, "2026-12-06", 999L)
        assertNotNull(snapshot)
        assertEquals(8, snapshot!!.grossUnits)
        assertEquals(1, snapshot.returnedUnits)
        assertEquals(7, snapshot.netUnits)
        assertEquals(119.92, snapshot.grossRevenueUsd, 0.01)
        assertEquals(83.94, snapshot.netRevenueUsd, 0.01)
        assertEquals("HTML", snapshot.source)
    }

    @Test
    fun parseDomText_extractsMetricsFromPlainText() {
        val domText = """
            Sales & Activations Summary
            Gross Units Sold: 34
            Chargebacks/Returns: 2
            Net Units Sold: 32
            Gross Steam Sales: ${'$'}509.66
            Net Steam Sales: ${'$'}356.76
        """.trimIndent()

        val snapshot = SteamPortalParser.parseDomText(domText, "2026-12-06", 555L)
        assertNotNull(snapshot)
        assertEquals(34, snapshot!!.grossUnits)
        assertEquals(2, snapshot.returnedUnits)
        assertEquals(32, snapshot.netUnits)
        assertEquals(509.66, snapshot.grossRevenueUsd, 0.01)
        assertEquals(356.76, snapshot.netRevenueUsd, 0.01)
        assertEquals("WEB_DOM", snapshot.source)
    }

    @Test
    fun parseDomText_returnsNullWhenUnrelatedText() {
        assertNull(SteamPortalParser.parseDomText("Welcome to Steamworks", "2026-12-06"))
    }

    @Test
    fun parseHtmlSummary_returnsNullWhenCellsHaveNoNumericValues() {
        val html = """
            <html><body>
              <table>
                <thead><tr><th>Package</th><th>Gross Units Sold</th><th>Gross Steam Sales</th></tr></thead>
                <tbody><tr><td>Loading...</td><td>-</td><td>--</td></tr></tbody>
              </table>
            </body></html>
        """.trimIndent()
        assertNull(SteamPortalParser.parseHtmlSummary(html, "2026-12-06"))
    }

    @Test
    fun parseHtmlSummary_parsesVerticalTodayKeyValueTable() {
        val html = """
            <html><body>
              <table>
                <tr><th>Lifetime Steam revenue (gross)</th><td>${'$'}70</td><td>(gross revenue, includes VAT, DLC and any bundles)</td></tr>
              </table>
              <table>
                <tr><th colspan="2">Today</th></tr>
                <tr><td>Steam revenue (gross)</td><td>${'$'}24.00</td></tr>
                <tr><td>Steam units</td><td>4</td></tr>
                <tr><td>Chargebacks/Returns</td><td>-1</td></tr>
              </table>
            </body></html>
        """.trimIndent()

        val snapshot = SteamPortalParser.parseHtmlSummary(html, "2026-12-06", 777L)
        assertNotNull(snapshot)
        assertEquals(4, snapshot!!.grossUnits)
        assertEquals(1, snapshot.returnedUnits)
        assertEquals(3, snapshot.netUnits)
        assertEquals(24.00, snapshot.grossRevenueUsd, 0.01)
        assertEquals("HTML_TODAY", snapshot.source)
    }

    @Test
    fun parseHtmlSummary_parsesTableWithTodayBannerRowAboveColumnHeaders() {
        val html = """
            <html><body>
              <table>
                <tr><th colspan="5">Today</th></tr>
                <tr>
                  <th>Package</th>
                  <th>Gross Units Sold</th>
                  <th>Chargebacks/Returns</th>
                  <th>Net Units Sold</th>
                  <th>Gross Steam Sales</th>
                </tr>
                <tr>
                  <td>Sample Game</td>
                  <td>5</td>
                  <td>1</td>
                  <td>4</td>
                  <td>${'$'}29.95</td>
                </tr>
              </table>
            </body></html>
        """.trimIndent()

        val snapshot = SteamPortalParser.parseHtmlSummary(html, "2026-12-06", 888L)
        assertNotNull(snapshot)
        assertEquals(5, snapshot!!.grossUnits)
        assertEquals(1, snapshot.returnedUnits)
        assertEquals(4, snapshot.netUnits)
        assertEquals(29.95, snapshot.grossRevenueUsd, 0.01)
        assertEquals("HTML", snapshot.source)
    }

    @Test
    fun parseHtmlSummary_extractsLifetimeUsdAndPrefersSteamUnitsOverTotalUnits() {
        val html = """
            <html><body>
              <table>
                <tr><th>Lifetime Steam revenue (gross)</th><td>${'$'}70</td><td>(gross revenue)</td></tr>
              </table>
              <table>
                <tr><th>Today</th></tr>
                <tr><td>Steam units</td><td>3</td></tr>
                <tr><td>Retail activations</td><td>10</td></tr>
                <tr><td>Total units</td><td>13</td></tr>
              </table>
            </body></html>
        """.trimIndent()

        val snapshot = SteamPortalParser.parseHtmlSummary(html, "2026-12-07", 999L)
        assertNotNull(snapshot)
        assertEquals(3, snapshot!!.grossUnits)
        assertEquals(70.0, snapshot.lifetimeGrossUsd!!, 0.01)
        assertEquals("HTML_TODAY", snapshot.source)
    }
}
