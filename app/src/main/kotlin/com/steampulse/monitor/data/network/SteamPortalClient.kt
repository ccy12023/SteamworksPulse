package com.steampulse.monitor.data.network

import com.steampulse.monitor.data.model.PortalSalesSnapshot
import java.net.ProtocolException
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

internal fun isAllowedSteamHost(host: String): Boolean {
    val lower = host.lowercase()
    return lower == "steampowered.com" ||
        lower.endsWith(".steampowered.com") ||
        lower == "steamgames.com" ||
        lower.endsWith(".steamgames.com")
}

sealed class PortalFetchResult {
    data class Success(
        val snapshot: PortalSalesSnapshot,
        val debugInfo: String = "",
        val updatedCookies: String? = null
    ) : PortalFetchResult()

    data class SessionExpired(val reason: String) : PortalFetchResult()
    data class ParseWarning(val reason: String, val debugInfo: String = "") : PortalFetchResult()
    data class Error(val message: String) : PortalFetchResult()
}

internal class SeededCookieJar(initialCookieHeader: String) : CookieJar {
    private val store = ConcurrentHashMap<String, String>()

    init {
        initialCookieHeader.split(";").forEach { pair ->
            val trimmed = pair.trim()
            val eqIdx = trimmed.indexOf('=')
            if (eqIdx > 0) {
                val name = trimmed.substring(0, eqIdx).trim()
                val value = trimmed.substring(eqIdx + 1).trim()
                if (name.isNotEmpty()) {
                    store[name] = value
                }
            }
        }
    }

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        for (cookie in cookies) {
            if (cookie.value.equals("deleted", ignoreCase = true) ||
                cookie.expiresAt < System.currentTimeMillis()
            ) {
                store.remove(cookie.name)
            } else {
                store[cookie.name] = cookie.value
            }
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        if (!url.isHttps || !isAllowedSteamHost(url.host)) {
            return emptyList()
        }
        val host = url.host.lowercase()
        return store.entries.map { (name, value) ->
            Cookie.Builder()
                .name(name)
                .value(value)
                .domain(host)
                .path("/")
                .build()
        }
    }

    fun exportCookieHeader(): String =
        store.entries.joinToString("; ") { "${it.key}=${it.value}" }
}

class SteamPortalClient(
    private val httpClient: OkHttpClient = SteamHttpClient.client
) {
    fun currentPacificDate(): String {
        val nowPt = ZonedDateTime.now(ZoneId.of("America/Los_Angeles"))
        return nowPt.format(DateTimeFormatter.ISO_LOCAL_DATE)
    }

    suspend fun fetchTodaySales(
        appId: Long,
        cookies: String,
        nowMillis: Long = System.currentTimeMillis()
    ): PortalFetchResult = withContext(Dispatchers.IO) {
        if (appId <= 0L) {
            return@withContext PortalFetchResult.Error("尚未设置 AppID")
        }
        if (cookies.isBlank()) {
            return@withContext PortalFetchResult.SessionExpired("尚未同步 Steamworks 登录态")
        }

        val todayPt = currentPacificDate()
        val detailsUrl =
            "https://partner.steampowered.com/app/details/$appId/?dateStart=$todayPt&dateEnd=$todayPt"
        val cookieJar = SeededCookieJar(cookies)
        val scopedClient = httpClient.newBuilder()
            .cookieJar(cookieJar)
            .build()

        runCatching {
            val req = Request.Builder()
                .url(detailsUrl)
                .header("User-Agent", SteamHttpClient.DESKTOP_USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .build()

            val (finalUrl, html) = scopedClient.newCall(req).execute().use { resp ->
                if (resp.code == 401 || resp.code == 403) {
                    return@withContext PortalFetchResult.SessionExpired("Steamworks 返回 ${resp.code}，请重新扫码登录")
                }
                if (!resp.isSuccessful) {
                    return@withContext PortalFetchResult.Error("Steamworks 请求失败 (HTTP ${resp.code})")
                }
                resp.request.url.toString() to (resp.body?.string().orEmpty())
            }

            if (SteamPortalParser.isLoginPage(finalUrl, html)) {
                return@withContext PortalFetchResult.SessionExpired("Steamworks 登录态已过期，请重新扫码登录")
            }

            val csvUrl = SteamPortalParser.findCsvExportUrl(html, finalUrl)
            val debugInfo = SteamPortalParser.summarizeHtmlDiagnostics(html, finalUrl, csvUrl)
            val updatedCookies = cookieJar.exportCookieHeader().takeIf { it.isNotBlank() }

            val csvHttpUrl = csvUrl?.toHttpUrlOrNull()?.takeIf { it.isHttps && isAllowedSteamHost(it.host) }
            if (csvHttpUrl != null) {
                val csvReq = Request.Builder()
                    .url(csvHttpUrl)
                    .header("User-Agent", SteamHttpClient.DESKTOP_USER_AGENT)
                    .header("Referer", finalUrl)
                    .build()
                scopedClient.newCall(csvReq).execute().use { csvResp ->
                    if (csvResp.isSuccessful) {
                        val csvBody = csvResp.body?.string().orEmpty()
                        val parsedCsv = SteamPortalParser.parseCsvReport(
                            csvText = csvBody,
                            targetDatePt = todayPt,
                            appId = appId,
                            nowMillis = nowMillis
                        )
                        if (parsedCsv != null) {
                            val lifetimeUsd = SteamPortalParser.extractLifetimeGrossUsd(html)
                            return@withContext PortalFetchResult.Success(
                                snapshot = parsedCsv.copy(lifetimeGrossUsd = lifetimeUsd),
                                debugInfo = debugInfo,
                                updatedCookies = updatedCookies
                            )
                        }
                    }
                }
            }

            val parsedHtml = SteamPortalParser.parseHtmlSummary(
                html = html,
                targetDatePt = todayPt,
                nowMillis = nowMillis
            )
            if (parsedHtml != null) {
                return@withContext PortalFetchResult.Success(
                    snapshot = parsedHtml,
                    debugInfo = debugInfo,
                    updatedCookies = updatedCookies
                )
            }

            PortalFetchResult.ParseWarning(
                reason = "已登录 Steamworks，但未在当前页面识别到今日销量表格（可在「后台」标签页手动提取）",
                debugInfo = debugInfo
            )
        }.getOrElse { err ->
            val msg = err.message.orEmpty()
            if (err is ProtocolException && msg.contains("Too many follow-up requests", ignoreCase = true)) {
                PortalFetchResult.SessionExpired("Steamworks 登录态已失效（重定向循环），请在「后台」重新扫码登录")
            } else {
                PortalFetchResult.Error(msg.ifBlank { "网络请求异常" })
            }
        }
    }
}
