package com.steampulse.monitor.data.network

import com.steampulse.monitor.data.model.DiscussionTopic
import com.steampulse.monitor.data.model.ReviewItem
import com.steampulse.monitor.data.model.ReviewSummary
import com.steampulse.monitor.data.model.StorePriceInfo
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

class SteamPublicApi(
    private val httpClient: OkHttpClient = SteamHttpClient.client
) {
    private val json = Json { ignoreUnknownKeys = true }

    private val shortClient: OkHttpClient by lazy {
        httpClient.newBuilder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    suspend fun fetchCurrentPlayers(appId: Long): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val url =
                "https://api.steampowered.com/ISteamUserStats/GetNumberOfCurrentPlayers/v1/?appid=$appId"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", SteamHttpClient.DESKTOP_USER_AGENT)
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                val body = resp.body?.string() ?: error("Empty response")
                val root = json.parseToJsonElement(body).jsonObject
                val response = root["response"]?.jsonObject ?: error("Missing response")
                val result = response["result"]?.jsonPrimitive?.intOrNull ?: 0
                if (result != 1) error("Steam API result=$result")
                response["player_count"]?.jsonPrimitive?.intOrNull ?: 0
            }
        }
    }

    suspend fun fetchRecentReviews(
        appId: Long,
        nowMillis: Long = System.currentTimeMillis()
    ): Result<ReviewSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val inputJson =
                """{"appid":$appId,"languages":["all"],"filter":1,"purchase_type":0,"num_per_page":20}"""
            val encoded = URLEncoder.encode(inputJson, Charsets.UTF_8.name())
            val url =
                "https://api.steampowered.com/IUserReviewsService/GetAppReviews/v1/?input_json=$encoded"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", SteamHttpClient.DESKTOP_USER_AGENT)
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                val body = resp.body?.string() ?: error("Empty response")
                parseReviewsJson(body, nowMillis)
            }
        }
    }

    suspend fun fetchGameName(appId: Long): Result<String?> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "https://store.steampowered.com/api/appdetails?appids=$appId&l=schinese"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", SteamHttpClient.DESKTOP_USER_AGENT)
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                val body = resp.body?.string() ?: error("Empty response")
                val root = json.parseToJsonElement(body).jsonObject
                val appNode = root[appId.toString()]?.jsonObject ?: return@use null
                val success = appNode["success"]?.jsonPrimitive?.booleanOrNull ?: false
                if (!success) return@use null
                appNode["data"]?.jsonObject?.get("name")?.jsonPrimitive?.content
            }
        }
    }

    suspend fun fetchDiscussions(appId: Long): Result<List<DiscussionTopic>> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "https://steamcommunity.com/app/$appId/discussions/"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", SteamHttpClient.DESKTOP_USER_AGENT)
                .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                val html = resp.body?.string() ?: error("Empty response")
                SteamCommunityParser.parseDiscussionsHtml(html, appId)
            }
        }
    }

    suspend fun fetchStorePrice(
        appId: Long,
        nowMillis: Long = System.currentTimeMillis()
    ): Result<StorePriceInfo?> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "https://store.steampowered.com/api/appdetails?appids=$appId&cc=cn&l=schinese"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", SteamHttpClient.DESKTOP_USER_AGENT)
                .build()
            val priceObj = httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                val body = resp.body?.string() ?: error("Empty response")
                val root = json.parseToJsonElement(body).jsonObject
                val appNode = root[appId.toString()]?.jsonObject ?: return@use null
                val success = appNode["success"]?.jsonPrimitive?.booleanOrNull ?: false
                if (!success) return@use null
                appNode["data"]?.jsonObject?.get("price_overview")?.jsonObject
            } ?: return@runCatching null

            val currency = priceObj["currency"]?.jsonPrimitive?.content ?: "CNY"
            val initialFormatted = priceObj["initial_formatted"]?.jsonPrimitive?.content ?: ""
            val finalFormatted = priceObj["final_formatted"]?.jsonPrimitive?.content ?: ""
            val discountPct = priceObj["discount_percent"]?.jsonPrimitive?.intOrNull ?: 0

            val endTs = if (discountPct > 0) {
                runCatching {
                    val pageReq = Request.Builder()
                        .url("https://store.steampowered.com/app/$appId/?cc=cn&l=schinese")
                        .header("User-Agent", SteamHttpClient.DESKTOP_USER_AGENT)
                        .build()
                    shortClient.newCall(pageReq).execute().use { pageResp ->
                        if (pageResp.isSuccessful) {
                            SteamCommunityParser.extractDiscountEndTimestamp(pageResp.body?.string().orEmpty())
                        } else null
                    }
                }.getOrNull()
            } else null

            StorePriceInfo(
                currency = currency,
                initialFormatted = initialFormatted,
                finalFormatted = finalFormatted,
                discountPercent = discountPct,
                discountEndTimestamp = endTs,
                fetchedAtMillis = nowMillis
            )
        }
    }

    suspend fun translateTextToChinese(text: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = text.trim()
            if (trimmed.isBlank()) return@runCatching ""
            val encoded = URLEncoder.encode(trimmed.take(1500), Charsets.UTF_8.name())
            val url =
                "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=zh-CN&dt=t&q=$encoded"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", SteamHttpClient.DESKTOP_USER_AGENT)
                .build()
            shortClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                val body = resp.body?.string() ?: error("Empty response")
                val arr = json.parseToJsonElement(body).jsonArray
                val sentences = arr.firstOrNull()?.jsonArray ?: error("Unexpected translate response")
                val sb = StringBuilder()
                for (s in sentences) {
                    val seg = s.jsonArray.firstOrNull()?.jsonPrimitive?.content
                    if (!seg.isNullOrEmpty()) sb.append(seg)
                }
                sb.toString().ifBlank { error("Empty translation") }
            }
        }
    }

    internal fun parseReviewsJson(body: String, nowMillis: Long): ReviewSummary {
        val root = json.parseToJsonElement(body).jsonObject
        val payload = root["response"]?.jsonObject ?: root
        if (root["response"] == null) {
            val success = root["success"]?.jsonPrimitive?.intOrNull ?: 0
            if (success != 1) error("Steam reviews API success=$success")
        }

        val summaryObj = payload["query_summary"]?.jsonObject
            ?: error("Missing query_summary in reviews response")
        val totalPositive = summaryObj["total_positive"]?.jsonPrimitive?.intOrNull ?: 0
        val totalNegative = summaryObj["total_negative"]?.jsonPrimitive?.intOrNull ?: 0
        val totalReviews = summaryObj["total_reviews"]?.jsonPrimitive?.intOrNull
            ?: (totalPositive + totalNegative)
        val scoreDesc = summaryObj["review_score_desc"]?.jsonPrimitive?.content ?: ""

        val reviewsArr = payload["reviews"]?.jsonArray ?: emptyList()
        val items = reviewsArr.mapNotNull { elem ->
            val obj = elem.jsonObject
            val id = obj["recommendationid"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val votedUp = obj["voted_up"]?.jsonPrimitive?.booleanOrNull ?: true
            val language = obj["language"]?.jsonPrimitive?.content ?: "unknown"
            val reviewText = obj["review"]?.jsonPrimitive?.content ?: ""
            val playtimeMinutes = obj["author"]?.jsonObject
                ?.get("playtime_forever")?.jsonPrimitive?.intOrNull ?: 0
            val timestamp = obj["timestamp_created"]?.jsonPrimitive?.longOrNull ?: 0L
            val timestampUpdated = obj["timestamp_updated"]?.jsonPrimitive?.longOrNull ?: timestamp
            val steamPurchase = obj["steam_purchase"]?.jsonPrimitive?.booleanOrNull ?: true
            val refunded = obj["refunded"]?.jsonPrimitive?.booleanOrNull ?: false
            val earlyAccess = obj["written_during_early_access"]?.jsonPrimitive?.booleanOrNull ?: false
            val votesUp = obj["votes_up"]?.jsonPrimitive?.intOrNull ?: 0
            ReviewItem(
                recommendationId = id,
                votedUp = votedUp,
                language = language,
                reviewText = reviewText,
                playtimeHours = kotlin.math.round((playtimeMinutes / 60.0) * 10.0) / 10.0,
                timestampCreated = timestamp,
                timestampUpdated = timestampUpdated,
                steamPurchase = steamPurchase,
                refunded = refunded,
                earlyAccess = earlyAccess,
                votesUp = votesUp
            )
        }

        return ReviewSummary(
            totalPositive = totalPositive,
            totalNegative = totalNegative,
            totalReviews = totalReviews,
            reviewScoreDesc = scoreDesc,
            recentReviews = items,
            fetchedAtMillis = nowMillis
        )
    }
}
