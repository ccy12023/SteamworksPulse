package com.steampulse.monitor.ui.screens

import android.annotation.SuppressLint
import android.content.Intent
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.steampulse.monitor.data.network.SteamHttpClient
import com.steampulse.monitor.ui.theme.SteamPositiveGreen
import com.steampulse.monitor.ui.theme.SteamSurfaceDark
import com.steampulse.monitor.ui.theme.SteamTextMuted
import org.json.JSONTokener

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PortalWebViewScreen(
    appId: Long,
    onSyncCookiesAndDom: (cookies: String, domText: String?) -> Unit
) {
    val targetUrl = remember(appId) {
        if (appId > 0L) {
            "https://partner.steampowered.com/app/details/$appId/"
        } else {
            "https://partner.steampowered.com/"
        }
    }

    val context = LocalContext.current
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var progress by remember { mutableIntStateOf(0) }
    var currentTitle by remember { mutableStateOf("Steamworks 后台") }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.stopLoading()
            webViewRef?.destroy()
            webViewRef = null
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Surface(color = SteamSurfaceDark, modifier = Modifier.fillMaxWidth()) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        IconButton(onClick = {
                            if (webViewRef?.canGoBack() == true) webViewRef?.goBack()
                        }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                        }
                        IconButton(onClick = { webViewRef?.reload() }) {
                            Icon(Icons.Default.Refresh, contentDescription = "刷新")
                        }
                        Column(modifier = Modifier.padding(end = 8.dp)) {
                            Text(
                                text = currentTitle,
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "登录并打开销量页后点右侧同步",
                                style = MaterialTheme.typography.labelSmall,
                                color = SteamTextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Button(
                        onClick = {
                            val wv = webViewRef
                            val cm = CookieManager.getInstance()
                            cm.flush()
                            val partnerCookies = cm.getCookie("https://partner.steampowered.com").orEmpty()
                            val steamCookies = cm.getCookie("https://steampowered.com").orEmpty()
                            val mergedCookies = mergeCookieStrings(partnerCookies, steamCookies)

                            if (wv != null) {
                                wv.evaluateJavascript("document.body ? document.body.innerText : ''") { raw ->
                                    val decoded = runCatching {
                                        if (raw.isNullOrBlank() || raw == "null") null
                                        else JSONTokener(raw).nextValue()?.toString()
                                    }.getOrNull()
                                    onSyncCookiesAndDom(mergedCookies, decoded)
                                }
                            } else {
                                onSyncCookiesAndDom(mergedCookies, null)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = SteamPositiveGreen),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            Icons.Default.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            "同步登录态",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                if (progress in 1..99) {
                    LinearProgressIndicator(
                        progress = { progress / 100f },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    val cm = CookieManager.getInstance()
                    cm.setAcceptCookie(true)
                    cm.setAcceptThirdPartyCookies(this, true)

                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.userAgentString = SteamHttpClient.DESKTOP_USER_AGENT
                    settings.useWideViewPort = true
                    settings.loadWithOverviewMode = true
                    settings.builtInZoomControls = true
                    settings.displayZoomControls = false

                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?
                        ): Boolean {
                            val uri = request?.url ?: return false
                            val scheme = uri.scheme?.lowercase().orEmpty()
                            if (scheme != "https" && scheme != "http") {
                                return true
                            }
                            val host = uri.host?.lowercase().orEmpty()
                            if (scheme == "https" && isOfficialValveHost(host)) {
                                return false
                            }
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                            }
                            return true
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            CookieManager.getInstance().flush()
                        }
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                            progress = newProgress
                        }

                        override fun onReceivedTitle(view: WebView?, title: String?) {
                            if (!title.isNullOrBlank()) currentTitle = title
                        }
                    }
                    loadUrl(targetUrl)
                    webViewRef = this
                }
            },
            update = { view ->
                webViewRef = view
            }
        )
    }
}

private fun isOfficialValveHost(host: String): Boolean {
    val allowed = listOf(
        "steampowered.com",
        "steamcommunity.com",
        "steamgames.com",
        "valvesoftware.com",
        "steamstatic.com"
    )
    return allowed.any { domain -> host == domain || host.endsWith(".$domain") }
}

private fun mergeCookieStrings(first: String, second: String): String {
    val map = linkedMapOf<String, String>()
    for (source in listOf(second, first)) {
        source.split(";").forEach { pair ->
            val trimmed = pair.trim()
            val eqIdx = trimmed.indexOf('=')
            if (eqIdx > 0) {
                val k = trimmed.substring(0, eqIdx).trim()
                val v = trimmed.substring(eqIdx + 1).trim()
                map[k] = v
            }
        }
    }
    return map.entries.joinToString("; ") { "${it.key}=${it.value}" }
}
