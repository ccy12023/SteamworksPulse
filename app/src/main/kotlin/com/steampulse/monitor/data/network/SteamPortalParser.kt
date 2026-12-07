package com.steampulse.monitor.data.network

import com.steampulse.monitor.data.model.PortalSalesSnapshot
import java.net.URI
import org.jsoup.Jsoup

object SteamPortalParser {

    fun isLoginPage(finalUrl: String, html: String): Boolean {
        val lowerUrl = finalUrl.lowercase()
        if (lowerUrl.contains("/login") ||
            lowerUrl.contains("steamcommunity.com/login") ||
            lowerUrl.contains("partner.steampowered.com/login")
        ) {
            return true
        }
        val lowerHtml = html.lowercase()
        return lowerHtml.contains("new_login_page") ||
            lowerHtml.contains("login_btn_signin") ||
            (lowerHtml.contains("sign in") && lowerHtml.contains("password") && !lowerHtml.contains("gross units"))
    }

    fun findCsvExportUrl(html: String, baseUrl: String): String? {
        val doc = Jsoup.parse(html, baseUrl)
        val anchor = doc.select("a[href]").firstOrNull { el ->
            val href = el.attr("href")
            href.contains("report_csv.php", ignoreCase = true) ||
                href.contains("format=csv", ignoreCase = true)
        }
        if (anchor != null) {
            val resolved = anchor.absUrl("href").ifBlank { anchor.attr("href") }
            return resolveUrl(baseUrl, resolved)
        }

        val regex = Regex("""["']([^"']*report_csv\.php[^"']*)["']""", RegexOption.IGNORE_CASE)
        val match = regex.find(html)?.groupValues?.getOrNull(1) ?: return null
        return resolveUrl(baseUrl, match.replace("\\/", "/"))
    }

    private fun resolveUrl(baseUrl: String, raw: String): String? {
        if (raw.isBlank()) return null
        return runCatching {
            val unescaped = raw.replace("&amp;", "&")
            URI(baseUrl).resolve(unescaped).toString()
        }.getOrNull()
    }

    fun parseCsvReport(
        csvText: String,
        targetDatePt: String,
        appId: Long,
        nowMillis: Long = System.currentTimeMillis()
    ): PortalSalesSnapshot? {
        val lines = csvText.lines().filter { it.isNotBlank() }
        if (lines.isEmpty()) return null

        val headerIndex = lines.indexOfFirst { line ->
            val lower = line.lowercase()
            (lower.contains("gross units") || lower.contains("units")) &&
                (lower.contains("date") || lower.contains("gross steam sales") || lower.contains("net"))
        }
        if (headerIndex < 0) return null

        val headers = parseCsvLine(lines[headerIndex]).map { it.trim().lowercase() }
        val dateCol = headers.indexOfFirst { it == "date" || it.contains("date") }
        val grossUnitsCol = headers.indexOfFirst {
            !isMoneyHeader(it) && (it.contains("gross units") || it == "units sold" || it == "gross_units_sold")
        }
        val returnedCol = headers.indexOfFirst {
            !isMoneyHeader(it) && (it.contains("chargeback") || it.contains("return") || it.contains("refund"))
        }
        val netUnitsCol = headers.indexOfFirst {
            !isMoneyHeader(it) && (it.contains("net units") || it == "net_units_sold")
        }
        val grossRevCol = headers.indexOfFirst {
            it.contains("gross steam sales") || it.contains("gross revenue") || it.contains("gross_sales_usd")
        }
        val netRevCol = headers.indexOfFirst {
            it.contains("net steam sales") || it.contains("net revenue") || it.contains("net_sales_usd")
        }
        val appIdCol = headers.indexOfFirst { it == "appid" || it == "app id" || it == "id" }

        if (grossUnitsCol < 0 && netUnitsCol < 0) return null

        var grossUnits = 0
        var returnedUnits = 0
        var netUnits = 0
        var grossRevenue = 0.0
        var netRevenue = 0.0
        var matchedRows = 0

        for (i in (headerIndex + 1) until lines.size) {
            val cols = parseCsvLine(lines[i])
            if (cols.isEmpty()) continue
            val joined = cols.joinToString(" ").lowercase()
            if (joined.startsWith("total")) continue

            if (appId > 0L && appIdCol in cols.indices) {
                val rowAppId = cols[appIdCol].trim().toLongOrNull()
                if (rowAppId != null && rowAppId != appId) continue
            }

            if (dateCol in cols.indices) {
                val rowDate = cols[dateCol].trim().replace('/', '-')
                if (rowDate.matches(Regex("""\d{4}-\d{2}-\d{2}""")) && rowDate != targetDatePt) {
                    continue
                }
            }

            val gUnits = cols.getOrNull(grossUnitsCol)?.let(::parseIntSafe) ?: 0
            val rUnits = kotlin.math.abs(cols.getOrNull(returnedCol)?.let(::parseIntSafe) ?: 0)
            val nUnits = if (netUnitsCol >= 0) {
                cols.getOrNull(netUnitsCol)?.let(::parseIntSafe) ?: (gUnits - rUnits)
            } else {
                gUnits - rUnits
            }
            val gRev = cols.getOrNull(grossRevCol)?.let(::parseDoubleSafe) ?: 0.0
            val nRev = if (netRevCol >= 0) {
                cols.getOrNull(netRevCol)?.let(::parseDoubleSafe) ?: gRev
            } else {
                gRev
            }

            grossUnits += gUnits
            returnedUnits += rUnits
            netUnits += nUnits
            grossRevenue += gRev
            netRevenue += nRev
            matchedRows++
        }

        if (matchedRows == 0) return null

        return PortalSalesSnapshot(
            datePt = targetDatePt,
            grossUnits = grossUnits,
            returnedUnits = returnedUnits,
            netUnits = netUnits,
            grossRevenueUsd = round2(grossRevenue),
            netRevenueUsd = round2(netRevenue),
            source = "CSV",
            fetchedAtMillis = nowMillis
        )
    }

    fun extractLifetimeGrossUsd(html: String): Double? {
        val doc = Jsoup.parse(html)
        for (table in doc.select("table")) {
            for (row in table.select("tr")) {
                val cells = row.select("th, td").map { it.text().trim() }
                if (cells.size >= 2 && cells[0].contains("lifetime", ignoreCase = true) &&
                    (cells[0].contains("revenue", ignoreCase = true) || cells[0].contains("sales", ignoreCase = true))
                ) {
                    val amount = cells.drop(1).firstNotNullOfOrNull { cell ->
                        if (cell.contains("$")) parseDoubleSafe(cell) else null
                    }
                    if (amount != null) return round2(amount)
                }
            }
        }
        return null
    }

    fun parseHtmlSummary(
        html: String,
        targetDatePt: String,
        nowMillis: Long = System.currentTimeMillis()
    ): PortalSalesSnapshot? {
        val doc = Jsoup.parse(html)
        val tables = doc.select("table")
        val lifetimeUsd = extractLifetimeGrossUsd(html)

        // Pass 1: Horizontal multi-column tables (scan first 3 rows for column headers)
        var fallbackCandidate: PortalSalesSnapshot? = null
        for (table in tables) {
            val allRows = table.select("tr")
            var headerRowIdx = -1
            var headerCells: List<String> = emptyList()
            var grossUnitsIdx = -1
            var returnsIdx = -1
            var netUnitsIdx = -1
            var grossRevIdx = -1
            var netRevIdx = -1

            val maxHeaderScan = minOf(3, allRows.size)
            for (rIdx in 0 until maxHeaderScan) {
                val cells = allRows[rIdx].select("th, td").map { it.text().trim().lowercase() }
                if (cells.isEmpty()) continue
                val gU = cells.indexOfFirst {
                    !isMoneyHeader(it) && (it.contains("gross units") || it.contains("units sold") || it == "units")
                }
                val gR = cells.indexOfFirst {
                    it.contains("gross steam sales") || it.contains("gross revenue") || it.contains("gross sales")
                }
                if (gU >= 0 || gR >= 0) {
                    headerRowIdx = rIdx
                    headerCells = cells
                    grossUnitsIdx = gU
                    grossRevIdx = gR
                    returnsIdx = cells.indexOfFirst {
                        !isMoneyHeader(it) && (it.contains("chargeback") || it.contains("return") || it.contains("refund"))
                    }
                    netUnitsIdx = cells.indexOfFirst {
                        !isMoneyHeader(it) && it.contains("net units")
                    }
                    netRevIdx = cells.indexOfFirst {
                        it.contains("net steam sales") || it.contains("net revenue") || it.contains("net sales")
                    }
                    break
                }
            }

            if (headerRowIdx < 0 || headerCells.isEmpty()) continue

            val dataRows = allRows.drop(headerRowIdx + 1)
            val explicitTotalRow = dataRows.lastOrNull { row ->
                row.text().contains("total", ignoreCase = true)
            }
            val candidateRows = listOfNotNull(explicitTotalRow) + dataRows.filter { it != explicitTotalRow }

            for (row in candidateRows) {
                val cells = row.select("td, th").map { it.text().trim() }
                val parsedGrossUnits = cells.getOrNull(grossUnitsIdx)?.let(::parseIntSafe)
                val parsedGrossRev = cells.getOrNull(grossRevIdx)?.let(::parseDoubleSafe)
                if (parsedGrossUnits == null && parsedGrossRev == null) continue

                val gUnits = parsedGrossUnits ?: 0
                val rUnits = kotlin.math.abs(cells.getOrNull(returnsIdx)?.let(::parseIntSafe) ?: 0)
                val nUnits = if (netUnitsIdx >= 0) {
                    cells.getOrNull(netUnitsIdx)?.let(::parseIntSafe) ?: (gUnits - rUnits)
                } else {
                    gUnits - rUnits
                }
                val gRev = parsedGrossRev ?: 0.0
                val nRev = if (netRevIdx >= 0) {
                    cells.getOrNull(netRevIdx)?.let(::parseDoubleSafe) ?: gRev
                } else {
                    gRev
                }

                val snapshot = PortalSalesSnapshot(
                    datePt = targetDatePt,
                    grossUnits = gUnits,
                    returnedUnits = rUnits,
                    netUnits = nUnits,
                    grossRevenueUsd = round2(gRev),
                    netRevenueUsd = round2(nRev),
                    source = "HTML",
                    fetchedAtMillis = nowMillis,
                    lifetimeGrossUsd = lifetimeUsd
                )
                if (row == explicitTotalRow) {
                    return snapshot
                }
                if (fallbackCandidate == null) {
                    fallbackCandidate = snapshot
                }
                break
            }
        }
        if (fallbackCandidate != null) return fallbackCandidate

        // Pass 2: Vertical key-value "Today" summary table (e.g. T2[Today] on Steamworks /app/details/)
        for (table in tables) {
            val rows = table.select("tr")
            val firstRowText = rows.firstOrNull()?.text()?.trim()?.lowercase().orEmpty()
            val captionText = table.select("caption").text().trim().lowercase()
            val isTodayTable = firstRowText.contains("today") ||
                firstRowText.contains("今日") ||
                captionText.contains("today")

            var parsedExplicitSteamUnits: Int? = null
            var parsedTotalUnits: Int? = null
            var parsedReturnedUnits: Int? = null
            var parsedNetUnits: Int? = null
            var parsedGrossRev: Double? = null
            var parsedNetRev: Double? = null

            for (row in rows) {
                val cells = row.select("th, td").map { it.text().trim() }.filter { it.isNotBlank() }
                if (cells.size < 2) continue

                val label = cells[0].lowercase()
                val valueCandidates = cells.drop(1)

                // Single-row "Today" summary inside a multi-period table
                if ((label == "today" || label == "今天") && valueCandidates.isNotEmpty()) {
                    for (cell in valueCandidates) {
                        if (cell.contains("$")) {
                            val money = parseDoubleSafe(cell)
                            if (money != null && parsedGrossRev == null) parsedGrossRev = money
                        } else if (!cell.contains("%")) {
                            val num = parseIntSafe(cell)
                            if (num != null && parsedExplicitSteamUnits == null) parsedExplicitSteamUnits = num
                        }
                    }
                    continue
                }

                if (!isTodayTable) continue

                val firstNumericVal = valueCandidates.firstNotNullOfOrNull(::parseDoubleSafe) ?: continue

                when {
                    !isMoneyHeader(label) &&
                        (label.contains("net units") || label.contains("net steam units") || label.contains("净销量")) -> {
                        parsedNetUnits = firstNumericVal.toInt()
                    }
                    !isMoneyHeader(label) &&
                        (label.contains("refund") || label.contains("return") || label.contains("chargeback") || label.contains("退款")) -> {
                        parsedReturnedUnits = kotlin.math.abs(firstNumericVal.toInt())
                    }
                    !isMoneyHeader(label) && label.contains("steam units") -> {
                        parsedExplicitSteamUnits = firstNumericVal.toInt()
                    }
                    !isMoneyHeader(label) &&
                        (label.contains("units") || label.contains("销量") || label.contains("份数")) &&
                        !label.contains("lifetime") && !label.contains("free") &&
                        !label.contains("wishlist") && !label.contains("demo") &&
                        !label.contains("retail") && !label.contains("key") &&
                        !label.contains("activation") -> {
                        if (parsedTotalUnits == null) parsedTotalUnits = firstNumericVal.toInt()
                    }
                    (label.contains("net steam") || label.contains("net revenue") || label.contains("net sales") || label.contains("净收入")) -> {
                        parsedNetRev = firstNumericVal
                    }
                    (label.contains("gross") || label.contains("steam revenue") || label.contains("steam sales") || label.contains("revenue") || label.contains("收入")) &&
                        !label.contains("lifetime") && !label.contains("refund") &&
                        !label.contains("return") && !label.contains("tax") && !label.contains("vat") -> {
                        parsedGrossRev = firstNumericVal
                    }
                }
            }

            val resolvedGrossUnits = parsedExplicitSteamUnits ?: parsedTotalUnits
            if (resolvedGrossUnits != null || parsedNetUnits != null || parsedGrossRev != null) {
                val rUnits = parsedReturnedUnits ?: 0
                val gUnits = resolvedGrossUnits ?: ((parsedNetUnits ?: 0) + rUnits)
                val nUnits = parsedNetUnits ?: (gUnits - rUnits)
                val gRev = parsedGrossRev ?: parsedNetRev ?: 0.0
                val nRev = parsedNetRev ?: gRev
                return PortalSalesSnapshot(
                    datePt = targetDatePt,
                    grossUnits = gUnits,
                    returnedUnits = rUnits,
                    netUnits = nUnits,
                    grossRevenueUsd = round2(gRev),
                    netRevenueUsd = round2(nRev),
                    source = "HTML_TODAY",
                    fetchedAtMillis = nowMillis,
                    lifetimeGrossUsd = lifetimeUsd
                )
            }
        }

        // Pass 3: Plain-text DOM fallback
        return parseDomText(doc.body().text(), targetDatePt, nowMillis)
            ?.copy(lifetimeGrossUsd = lifetimeUsd)
    }

    fun summarizeHtmlDiagnostics(html: String, finalUrl: String, csvUrl: String?): String {
        val doc = Jsoup.parse(html)
        val path = runCatching { URI(finalUrl).path.ifBlank { "/" } }.getOrElse { finalUrl }
        val tables = doc.select("table")

        val todayTable = tables.firstOrNull { tbl ->
            tbl.select("tr").firstOrNull()?.text()?.contains("today", ignoreCase = true) == true
        }
        val todayRowsSummary = todayTable?.select("tr")?.take(8)?.joinToString(" | ") { row ->
            row.select("th, td").joinToString("=") { it.text().trim() }
        }?.take(260)

        val tableHeaders = tables.take(3).mapIndexed { idx, table ->
            val hdr = table.select("thead th, tr:first-child th, tr:first-child td")
                .map { it.text().trim() }
                .filter { it.isNotBlank() }
                .take(4)
                .joinToString("/")
            "T${idx + 1}[$hdr]"
        }.joinToString(" ")

        val reportLinks = doc.select("a[href]").mapNotNull { a ->
            val href = a.attr("href")
            val lower = href.lowercase()
            if (lower.contains("csv") || lower.contains("query") || lower.contains("sales") || lower.contains("report")) {
                runCatching { URI(finalUrl).resolve(href).path }.getOrNull()?.takeIf { it.isNotBlank() }
            } else {
                null
            }
        }.distinct().take(3).joinToString(",")

        val csvFlag = if (csvUrl != null) "CSV:yes" else "CSV:no"
        val title = doc.title().take(32)
        return buildString {
            append("$path | $csvFlag | title=$title | tables=${tables.size} $tableHeaders")
            if (!todayRowsSummary.isNullOrBlank()) append(" | todayRows=[$todayRowsSummary]")
            if (reportLinks.isNotBlank()) append(" | links=[$reportLinks]")
        }.trim()
    }

    private fun isMoneyHeader(header: String): Boolean =
        header.contains("usd") || header.contains("$") || header.contains("sales") || header.contains("revenue")

    fun parseDomText(
        plainText: String,
        targetDatePt: String,
        nowMillis: Long = System.currentTimeMillis()
    ): PortalSalesSnapshot? {
        if (plainText.isBlank()) return null

        val grossUnits = extractNumberNearLabel(
            plainText,
            listOf("Gross Units Sold", "Gross Units", "Total Units Sold")
        )?.toInt()

        val returnedUnits = extractNumberNearLabel(
            plainText,
            listOf("Chargebacks/Returns", "Returns", "Refunds")
        )?.let { kotlin.math.abs(it.toInt()) } ?: 0

        val netUnits = extractNumberNearLabel(
            plainText,
            listOf("Net Units Sold", "Net Units")
        )?.toInt()

        val grossRevenue = extractMoneyNearLabel(
            plainText,
            listOf("Gross Steam Sales", "Gross Revenue")
        )

        val netRevenue = extractMoneyNearLabel(
            plainText,
            listOf("Net Steam Sales", "Net Revenue")
        )

        if (grossUnits == null && grossRevenue == null) return null

        val finalGrossUnits = grossUnits ?: (netUnits ?: 0) + returnedUnits
        val finalNetUnits = netUnits ?: (finalGrossUnits - returnedUnits)
        val finalGrossRev = grossRevenue ?: netRevenue ?: 0.0
        val finalNetRev = netRevenue ?: finalGrossRev

        return PortalSalesSnapshot(
            datePt = targetDatePt,
            grossUnits = finalGrossUnits,
            returnedUnits = returnedUnits,
            netUnits = finalNetUnits,
            grossRevenueUsd = round2(finalGrossRev),
            netRevenueUsd = round2(finalNetRev),
            source = "WEB_DOM",
            fetchedAtMillis = nowMillis
        )
    }

    private fun extractNumberNearLabel(text: String, labels: List<String>): Double? {
        for (label in labels) {
            val regex = Regex(
                """${Regex.escape(label)}\s*[:：]?\s*(-?[\d,]+(?:\.\d+)?)""",
                RegexOption.IGNORE_CASE
            )
            val match = regex.find(text)?.groupValues?.getOrNull(1)
            if (match != null) {
                return parseDoubleSafe(match)
            }
        }
        return null
    }

    private fun extractMoneyNearLabel(text: String, labels: List<String>): Double? {
        for (label in labels) {
            val regex = Regex(
                """${Regex.escape(label)}\s*[:：]?\s*\$?\s*(-?[\d,]+(?:\.\d+)?)""",
                RegexOption.IGNORE_CASE
            )
            val match = regex.find(text)?.groupValues?.getOrNull(1)
            if (match != null) {
                return parseDoubleSafe(match)
            }
        }
        return null
    }

    internal fun parseCsvLine(line: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        current.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                ch == ',' && !inQuotes -> {
                    result.add(current.toString())
                    current.clear()
                }
                else -> current.append(ch)
            }
            i++
        }
        result.add(current.toString())
        return result
    }

    private fun parseIntSafe(raw: String): Int? =
        raw.replace(",", "").replace("$", "").trim().toDoubleOrNull()?.toInt()

    private fun parseDoubleSafe(raw: String): Double? =
        raw.replace(",", "").replace("$", "").trim().toDoubleOrNull()

    private fun round2(value: Double): Double = kotlin.math.round(value * 100.0) / 100.0
}
