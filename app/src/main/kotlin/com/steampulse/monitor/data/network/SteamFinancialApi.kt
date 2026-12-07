package com.steampulse.monitor.data.network

import com.steampulse.monitor.data.model.DailySalesRecord
import com.steampulse.monitor.data.model.WishlistDayRecord
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

data class ChangedDatesResponse(
    val dates: List<String>,
    val resultHighwatermark: String
)

data class DetailedSalesPage(
    val records: List<DetailedSaleRow>,
    val maxId: String
)

data class DetailedSaleRow(
    val date: String,
    val primaryAppId: Long,
    val countryCode: String,
    val grossUnitsSold: Int,
    val grossUnitsReturned: Int,
    val netUnitsSold: Int? = null,
    val grossSalesUsd: Double,
    val netSalesUsd: Double
)

data class FinancialSyncResult(
    val updatedHistory: List<DailySalesRecord>,
    val newHighwatermark: String,
    val syncedDateCount: Int
)

data class MultiGameFinancialSyncResult(
    val historyByApp: Map<Long, List<DailySalesRecord>>,
    val newHighwatermark: String,
    val syncedDateCount: Int
)

data class WishlistApiFetchResult(
    val record: WishlistDayRecord?,
    val appMinDate: String?
)

class SteamFinancialApi(
    private val httpClient: OkHttpClient = SteamHttpClient.client
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun getChangedDates(
        apiKey: String,
        highwatermark: String
    ): Result<ChangedDatesResponse> = withContext(Dispatchers.IO) {
        val trimmedKey = apiKey.trim()
        runCatching {
            val url = HttpUrl.Builder()
                .scheme("https")
                .host("partner.steam-api.com")
                .addPathSegments("IPartnerFinancialsService/GetChangedDatesForPartner/v1/")
                .addQueryParameter("key", trimmedKey)
                .addQueryParameter("highwatermark", highwatermark)
                .build()
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", SteamHttpClient.DESKTOP_USER_AGENT)
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("HTTP ${resp.code} (请确认使用的是 Financial Services 专属 API Key)")
                }
                val body = resp.body?.string() ?: error("Empty response")
                parseChangedDatesJson(body)
            }
        }.sanitizeFailure(trimmedKey)
    }

    suspend fun getDetailedSalesRowsForDate(
        apiKey: String,
        date: String
    ): Result<List<DetailedSaleRow>> = withContext(Dispatchers.IO) {
        val trimmedKey = apiKey.trim()
        runCatching {
            val allRows = mutableListOf<DetailedSaleRow>()
            var highwatermarkId = "0"
            var pageCount = 0
            val maxPages = 25

            while (pageCount < maxPages) {
                pageCount++
                val url = HttpUrl.Builder()
                    .scheme("https")
                    .host("partner.steam-api.com")
                    .addPathSegments("IPartnerFinancialsService/GetDetailedSales/v001/")
                    .addQueryParameter("key", trimmedKey)
                    .addQueryParameter("date", date)
                    .addQueryParameter("highwatermark_id", highwatermarkId)
                    .build()
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", SteamHttpClient.DESKTOP_USER_AGENT)
                    .build()
                val page = httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("HTTP ${resp.code}")
                    val body = resp.body?.string() ?: error("Empty response")
                    parseDetailedSalesPageJson(body)
                }
                allRows.addAll(page.records)
                if (page.records.isEmpty() || page.maxId == highwatermarkId || page.maxId == "0") {
                    break
                }
                val prevNum = highwatermarkId.toLongOrNull() ?: 0L
                val nextNum = page.maxId.toLongOrNull() ?: 0L
                if (nextNum <= prevNum) break
                highwatermarkId = page.maxId
            }

            allRows
        }.sanitizeFailure(trimmedKey)
    }

    suspend fun getDetailedSalesForDate(
        apiKey: String,
        date: String,
        appIdFilter: Long
    ): Result<DailySalesRecord> = withContext(Dispatchers.IO) {
        getDetailedSalesRowsForDate(apiKey, date).map { rows ->
            aggregateDailySales(date = date, rows = rows, appIdFilter = appIdFilter)
        }
    }

    suspend fun syncHistory(
        apiKey: String,
        appIdFilter: Long,
        currentHighwatermark: String,
        existingRecords: List<DailySalesRecord>
    ): Result<FinancialSyncResult> = withContext(Dispatchers.IO) {
        syncHistoryForGames(
            apiKey = apiKey,
            appIds = if (appIdFilter > 0L) listOf(appIdFilter) else emptyList(),
            currentHighwatermark = currentHighwatermark,
            existingByApp = mapOf(appIdFilter to existingRecords)
        ).map { multi ->
            FinancialSyncResult(
                updatedHistory = multi.historyByApp[appIdFilter].orEmpty(),
                newHighwatermark = multi.newHighwatermark,
                syncedDateCount = multi.syncedDateCount
            )
        }
    }

    suspend fun syncHistoryForGames(
        apiKey: String,
        appIds: List<Long>,
        currentHighwatermark: String,
        existingByApp: Map<Long, List<DailySalesRecord>>
    ): Result<MultiGameFinancialSyncResult> = withContext(Dispatchers.IO) {
        runCatching {
            val changed = getChangedDates(apiKey, currentHighwatermark).getOrThrow()
            val normalizedDates = changed.dates
                .map { it.replace('/', '-') }
                .distinct()
                .sortedDescending()
                .take(MAX_DATES_PER_SYNC)

            val targetIds = appIds.filter { it > 0L }.distinct().ifEmpty { listOf(0L) }
            val perAppMaps = targetIds.associateWith { id ->
                existingByApp[id].orEmpty().associateBy { it.date }.toMutableMap()
            }

            var syncedCount = 0
            for (date in normalizedDates) {
                val rows = getDetailedSalesRowsForDate(apiKey, date).getOrThrow()
                for (id in targetIds) {
                    val daily = aggregateDailySales(date = date, rows = rows, appIdFilter = id)
                    perAppMaps[id]?.set(daily.date, daily)
                }
                syncedCount++
            }

            val mergedByApp = perAppMaps.mapValues { (_, byDate) ->
                byDate.values.sortedByDescending { it.date }.take(MAX_HISTORY_DAYS)
            }

            MultiGameFinancialSyncResult(
                historyByApp = mergedByApp,
                newHighwatermark = changed.resultHighwatermark.ifBlank { currentHighwatermark },
                syncedDateCount = syncedCount
            )
        }
    }

    suspend fun getWishlistForDate(
        apiKey: String,
        appId: Long,
        date: String
    ): Result<WishlistApiFetchResult> = withContext(Dispatchers.IO) {
        val trimmedKey = apiKey.trim()
        runCatching {
            val url = HttpUrl.Builder()
                .scheme("https")
                .host("partner.steam-api.com")
                .addPathSegments("IPartnerFinancialsService/GetAppWishlistReporting/v1/")
                .addQueryParameter("key", trimmedKey)
                .addQueryParameter("appid", appId.toString())
                .addQueryParameter("date", date)
                .build()
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", SteamHttpClient.DESKTOP_USER_AGENT)
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                val body = resp.body?.string() ?: error("Empty response")
                parseWishlistResponse(body, date)
            }
        }.sanitizeFailure(trimmedKey)
    }

    suspend fun syncRecentWishlists(
        apiKey: String,
        appId: Long,
        existing: List<WishlistDayRecord>,
        daysBack: Int = 14
    ): Result<List<WishlistDayRecord>> = withContext(Dispatchers.IO) {
        runCatching {
            if (appId <= 0L) return@runCatching existing
            val todayUtc = LocalDate.now(ZoneOffset.UTC)
            val existingByDate = existing.associateBy { it.date }.toMutableMap()

            val candidateDates = (0L until daysBack.toLong()).map { offset ->
                todayUtc.minusDays(offset).format(DateTimeFormatter.ISO_LOCAL_DATE)
            }

            val datesToFetch = candidateDates.filterIndexed { index, dateStr ->
                index < 3 || !existingByDate.containsKey(dateStr)
            }

            for (dateStr in datesToFetch) {
                val res = getWishlistForDate(apiKey, appId, dateStr).getOrNull() ?: continue
                val rec = res.record
                if (rec != null) {
                    existingByDate[rec.date] = rec
                }
                val minDate = res.appMinDate?.replace('/', '-')
                if (minDate != null && dateStr < minDate) {
                    break
                }
            }

            existingByDate.values
                .sortedByDescending { it.date }
                .take(MAX_HISTORY_DAYS)
        }
    }

    internal fun parseChangedDatesJson(body: String): ChangedDatesResponse {
        val root = json.parseToJsonElement(body).jsonObject
        val resp = root["response"]?.jsonObject ?: error("Missing response object")
        val dates = resp["dates"]?.jsonArray
            ?.mapNotNull { it.jsonPrimitive.content.takeIf { s -> s.isNotBlank() } }
            ?: emptyList()
        val hwm = resp["result_highwatermark"]?.jsonPrimitive?.content ?: "0"
        return ChangedDatesResponse(dates = dates, resultHighwatermark = hwm)
    }

    internal fun parseDetailedSalesPageJson(body: String): DetailedSalesPage {
        val root = json.parseToJsonElement(body).jsonObject
        val resp = root["response"]?.jsonObject ?: error("Missing response object")
        val maxId = resp["max_id"]?.jsonPrimitive?.content ?: "0"
        val resultsArr = resp["results"]?.jsonArray ?: emptyList()

        val rows = resultsArr.mapNotNull { elem ->
            val obj = elem.jsonObject
            val date = (obj["date"]?.jsonPrimitive?.content ?: "").replace('/', '-')
            val primaryAppId = obj["primary_appid"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L
            val country = obj["country_code"]?.jsonPrimitive?.content ?: "OTHER"
            val grossUnits = obj["gross_units_sold"]?.jsonPrimitive?.content?.toIntOrNull()
                ?: obj["gross_units_sold"]?.jsonPrimitive?.intOrNull ?: 0
            val rawReturned = obj["gross_units_returned"]?.jsonPrimitive?.content?.toIntOrNull()
                ?: obj["gross_units_returned"]?.jsonPrimitive?.intOrNull ?: 0
            val returnedUnits = kotlin.math.abs(rawReturned)
            val netUnitsSold = obj["net_units_sold"]?.jsonPrimitive?.content?.toIntOrNull()
                ?: obj["net_units_sold"]?.jsonPrimitive?.intOrNull
            val grossUsd = obj["gross_sales_usd"]?.jsonPrimitive?.content?.toDoubleOrNull() ?: 0.0
            val netUsd = obj["net_sales_usd"]?.jsonPrimitive?.content?.toDoubleOrNull() ?: 0.0

            DetailedSaleRow(
                date = date,
                primaryAppId = primaryAppId,
                countryCode = country,
                grossUnitsSold = grossUnits,
                grossUnitsReturned = returnedUnits,
                netUnitsSold = netUnitsSold,
                grossSalesUsd = grossUsd,
                netSalesUsd = netUsd
            )
        }

        return DetailedSalesPage(records = rows, maxId = maxId)
    }

    internal fun parseWishlistJson(body: String, fallbackDate: String): WishlistDayRecord? {
        return parseWishlistResponse(body, fallbackDate).record
    }

    internal fun parseWishlistResponse(body: String, fallbackDate: String): WishlistApiFetchResult {
        val root = json.parseToJsonElement(body).jsonObject
        val resp = root["response"]?.jsonObject ?: return WishlistApiFetchResult(null, null)
        val appMinDate = resp["app_min_date"]?.jsonPrimitive?.content
        val date = (resp["date"]?.jsonPrimitive?.content ?: fallbackDate).replace('/', '-')
        val summary = resp["wishlist_summary"]?.jsonObject
            ?: return WishlistApiFetchResult(null, appMinDate)

        fun intField(obj: kotlinx.serialization.json.JsonObject, key: String): Int =
            obj[key]?.jsonPrimitive?.intOrNull
                ?: obj[key]?.jsonPrimitive?.content?.toIntOrNull()
                ?: 0

        val adds = intField(summary, "wishlist_adds")
        val deletes = intField(summary, "wishlist_deletes")
        val purchases = intField(summary, "wishlist_purchases")
        val gifts = intField(summary, "wishlist_gifts")
        val addsWin = intField(summary, "wishlist_adds_windows")
        val addsMac = intField(summary, "wishlist_adds_mac")
        val addsLinux = intField(summary, "wishlist_adds_linux")

        val countryArr = resp["country_summary"]?.jsonArray ?: emptyList()
        val countryMap = mutableMapOf<String, Int>()
        for (elem in countryArr) {
            val cObj = elem.jsonObject
            val code = cObj["country_code"]?.jsonPrimitive?.content.orEmpty()
            val actions = cObj["summary_actions"]?.jsonObject ?: continue
            val cAdds = intField(actions, "wishlist_adds")
            if (code.isNotBlank() && cAdds > 0) {
                countryMap[code] = cAdds
            }
        }
        val topCountries = countryMap.entries
            .sortedByDescending { it.value }
            .take(5)
            .associate { it.key to it.value }

        val record = WishlistDayRecord(
            date = date,
            adds = adds,
            deletes = deletes,
            purchases = purchases,
            gifts = gifts,
            addsWindows = addsWin,
            addsMac = addsMac,
            addsLinux = addsLinux,
            topCountries = topCountries
        )
        return WishlistApiFetchResult(record = record, appMinDate = appMinDate)
    }

    internal fun aggregateDailySales(
        date: String,
        rows: List<DetailedSaleRow>,
        appIdFilter: Long
    ): DailySalesRecord {
        val normalizedDate = date.replace('/', '-')
        val filtered = if (appIdFilter > 0L) {
            rows.filter { it.primaryAppId == appIdFilter }
        } else {
            rows
        }

        var grossUnits = 0
        var returnedUnits = 0
        var netUnits = 0
        var grossUsd = 0.0
        var netUsd = 0.0
        val countryCounts = mutableMapOf<String, Int>()

        for (row in filtered) {
            val absReturned = kotlin.math.abs(row.grossUnitsReturned)
            val rowNet = row.netUnitsSold ?: (row.grossUnitsSold - absReturned)
            grossUnits += row.grossUnitsSold
            returnedUnits += absReturned
            netUnits += rowNet
            grossUsd += row.grossSalesUsd
            netUsd += row.netSalesUsd
            if (row.countryCode.isNotBlank() && rowNet != 0) {
                countryCounts[row.countryCode] = (countryCounts[row.countryCode] ?: 0) + rowNet
            }
        }

        val topCountries = countryCounts.entries
            .filter { it.value > 0 }
            .sortedByDescending { it.value }
            .take(5)
            .associate { it.key to it.value }

        return DailySalesRecord(
            date = normalizedDate,
            grossUnits = grossUnits,
            returnedUnits = returnedUnits,
            netUnits = netUnits,
            grossRevenueUsd = round2(grossUsd),
            netRevenueUsd = round2(netUsd),
            topCountries = topCountries
        )
    }

    private fun round2(value: Double): Double = kotlin.math.round(value * 100.0) / 100.0

    private fun redactKey(message: String, apiKey: String): String {
        if (apiKey.isBlank()) return message
        return message.replace(apiKey, "***")
    }

    private fun <T> Result<T>.sanitizeFailure(apiKey: String): Result<T> {
        val err = exceptionOrNull() ?: return this
        val msg = err.message ?: return this
        val sanitized = redactKey(msg, apiKey)
        return if (sanitized == msg) this else Result.failure(IllegalStateException(sanitized))
    }

    companion object {
        private const val MAX_DATES_PER_SYNC = 30
        private const val MAX_HISTORY_DAYS = 90
    }
}
