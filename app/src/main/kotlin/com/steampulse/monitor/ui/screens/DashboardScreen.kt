package com.steampulse.monitor.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AttachMoney
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.LocalOffer
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Paid
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Summarize
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.steampulse.monitor.data.model.AlertEvent
import com.steampulse.monitor.data.model.AlertType
import com.steampulse.monitor.data.model.MonitorState
import com.steampulse.monitor.data.model.PortalSessionStatus
import com.steampulse.monitor.data.model.SyncLogEntry
import com.steampulse.monitor.ui.theme.SteamCardHighlight
import com.steampulse.monitor.ui.theme.SteamErrorRed
import com.steampulse.monitor.ui.theme.SteamPositiveGreen
import com.steampulse.monitor.ui.theme.SteamPrimaryBlue
import com.steampulse.monitor.ui.theme.SteamSurfaceDark
import com.steampulse.monitor.ui.theme.SteamSurfaceHigh
import com.steampulse.monitor.ui.theme.SteamTextMuted
import com.steampulse.monitor.ui.theme.SteamTextPrimary
import com.steampulse.monitor.ui.theme.SteamWarningAmber
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DashboardScreen(
    state: MonitorState,
    isServiceRunning: Boolean,
    onToggleMonitoring: (Boolean) -> Unit,
    onPollNow: () -> Unit,
    onSwitchGame: (Long) -> Unit,
    onNavigateToPortal: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onSendTestNotification: () -> Unit,
    onClearAlerts: () -> Unit
) {
    val games = state.config.effectiveGames()
    val telemetry = state.activeTelemetry()
    var showSyncLogs by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (games.size > 1) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    games.forEach { g ->
                        FilterChip(
                            selected = g.appId == state.config.appId,
                            onClick = { onSwitchGame(g.appId) },
                            label = {
                                Text(g.gameName.ifBlank { "App ${g.appId}" })
                            }
                        )
                    }
                }
            }
        }

        item {
            MonitorStatusCard(
                state = state,
                isServiceRunning = isServiceRunning,
                onToggleMonitoring = onToggleMonitoring,
                onPollNow = onPollNow
            )
        }

        if (games.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = SteamCardHighlight),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            "第一步：配置你的游戏 AppID",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = SteamPrimaryBlue
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "填写 Steam AppID 后即可自动拉取实时在线人数与评测，并通过后台 WebView 登录监控准实时销量。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = SteamTextPrimary
                        )
                        Spacer(Modifier.height(10.dp))
                        Button(onClick = onNavigateToSettings) {
                            Text("前往设置 AppID")
                        }
                    }
                }
            }
        } else if (telemetry.portalStatus == PortalSessionStatus.NOT_CONFIGURED ||
            telemetry.portalStatus == PortalSessionStatus.EXPIRED
        ) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = SteamCardHighlight),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (telemetry.portalStatus == PortalSessionStatus.EXPIRED) {
                                    "Steamworks 登录态已过期"
                                } else {
                                    "去登录 Steamworks 后台"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = SteamWarningAmber
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "在「后台」标签页扫码登录后点击同步，即可每 ${state.config.portalPollMinutes} 分钟监控今日销量与退款。",
                                style = MaterialTheme.typography.bodySmall,
                                color = SteamTextPrimary
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Button(
                            onClick = onNavigateToPortal,
                            colors = ButtonDefaults.buttonColors(containerColor = SteamPrimaryBlue)
                        ) {
                            Text("去登录")
                        }
                    }
                }
            }
        }

        item {
            KpiGrid(state = state)
        }

        val price = telemetry.storePrice
        if (price != null && price.discountPercent > 0) {
            item {
                DiscountCountdownCard(
                    initialFormatted = price.initialFormatted,
                    finalFormatted = price.finalFormatted,
                    discountPercent = price.discountPercent,
                    discountEndTimestamp = price.discountEndTimestamp
                )
            }
        }

        item {
            MilestonesProgressCard(state = state)
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onSendTestNotification,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        Icons.Default.NotificationsActive,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("发送测试通知")
                }
                FilledTonalButton(
                    onClick = onNavigateToPortal,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("打开后台网页")
                }
            }
        }

        item {
            SyncLogsCard(
                logs = state.syncLogs.take(10),
                expanded = showSyncLogs,
                onToggleExpand = { showSyncLogs = !showSyncLogs }
            )
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    "实时通知记录 (${state.alerts.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                if (state.alerts.isNotEmpty()) {
                    TextButton(onClick = onClearAlerts) {
                        Icon(
                            Icons.Default.DeleteSweep,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("清空")
                    }
                }
            }
        }

        if (state.alerts.isEmpty()) {
            item {
                Surface(
                    color = SteamSurfaceDark,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "暂无提醒事件。\n提示：首次同步会记录当前基线数据，之后每当销量、退款、愿望单、新评测或在线人数变化时会自动弹通知。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = SteamTextMuted,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(state.alerts, key = { it.id }) { alert ->
                AlertTimelineCard(alert = alert)
            }
        }
    }
}

@Composable
private fun MonitorStatusCard(
    state: MonitorState,
    isServiceRunning: Boolean,
    onToggleMonitoring: (Boolean) -> Unit,
    onPollNow: () -> Unit
) {
    val telemetry = state.activeTelemetry()

    Card(
        colors = CardDefaults.cardColors(containerColor = SteamSurfaceDark),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = state.config.gameName.ifBlank { "SteamPulse 监控" },
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val idText = if (state.config.appId > 0L) {
                        val extra = if (state.config.effectiveGames().size > 1) {
                            " · 共监控 ${state.config.effectiveGames().size} 款"
                        } else ""
                        "AppID: ${state.config.appId}$extra"
                    } else {
                        "AppID 未设置"
                    }
                    Text(
                        text = idText,
                        style = MaterialTheme.typography.bodySmall,
                        color = SteamTextMuted
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    val (statusLabel, statusColor) = when {
                        state.monitoringEnabled && isServiceRunning -> "后台运行中" to SteamPositiveGreen
                        state.monitoringEnabled && !isServiceRunning -> "闹钟+Worker保活" to SteamPrimaryBlue
                        else -> "已暂停" to SteamTextMuted
                    }
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = statusColor
                    )
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = state.monitoringEnabled,
                        onCheckedChange = onToggleMonitoring,
                        colors = SwitchDefaults.colors(checkedTrackColor = SteamPositiveGreen)
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val (badgeColor, badgeText) = when (telemetry.portalStatus) {
                    PortalSessionStatus.ACTIVE -> SteamPositiveGreen to "后台已登录"
                    PortalSessionStatus.EXPIRED -> SteamErrorRed to "登录态过期"
                    PortalSessionStatus.PARSE_WARNING -> SteamWarningAmber to "页面待校准"
                    PortalSessionStatus.NOT_CONFIGURED -> SteamTextMuted to "未登录后台"
                }

                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(badgeColor)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(badgeText, style = MaterialTheme.typography.labelMedium, color = badgeColor)
                        val latestSync = maxOf(
                            telemetry.lastPortalSyncMillis,
                            telemetry.lastPublicSyncMillis,
                            telemetry.financialLastSyncMillis
                        )
                        if (latestSync > 0L) {
                            Text(
                                text = " · ${formatTime(latestSync)} 更新",
                                style = MaterialTheme.typography.labelSmall,
                                color = SteamTextMuted
                            )
                        }
                    }

                    val nextSync = listOf(state.nextPublicSyncMillis, state.nextPortalSyncMillis)
                        .filter { it > 0L }
                        .minOrNull()
                    if (state.monitoringEnabled && nextSync != null) {
                        Text(
                            text = "下次自动刷新：${formatClock(nextSync)}（公开 ${state.config.publicPollMinutes}分 / 后台 ${state.config.portalPollMinutes}分）",
                            style = MaterialTheme.typography.labelSmall,
                            color = SteamTextMuted
                        )
                    }
                }

                FilledTonalButton(
                    onClick = onPollNow,
                    enabled = !state.isPollingNow,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    if (state.isPollingNow) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                    Spacer(Modifier.width(4.dp))
                    Text("立即刷新", style = MaterialTheme.typography.labelMedium)
                }
            }

            if (telemetry.portalStatusMessage.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = telemetry.portalStatusMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = SteamTextMuted
                )
            }
        }
    }
}

@Composable
private fun KpiGrid(state: MonitorState) {
    val telemetry = state.activeTelemetry()
    val sales = telemetry.portalSales
    val ccu = telemetry.ccu
    val reviews = telemetry.reviews
    val cfg = state.config

    val totalNetUsd = telemetry.dailyHistory.sumOf { it.netRevenueUsd }
    val estTakeUsd = totalNetUsd * (1.0 - cfg.steamCutPercent / 100.0)
    val estTakeCny = estTakeUsd * cfg.usdToCnyRate

    val wl7 = telemetry.wishlistHistory.take(7)
    val wlAdds7 = wl7.sumOf { it.adds }
    val wlBuys7 = wl7.sumOf { it.purchases }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            KpiCard(
                modifier = Modifier.weight(1f),
                title = "今日销量 (PT)",
                value = sales?.let { "${it.grossUnits} 份" } ?: "--",
                subtitle = sales?.let {
                    "\$${String.format(Locale.US, "%.2f", it.grossRevenueUsd)} · 净 ${it.netUnits} 份"
                } ?: "需登录后台同步",
                icon = Icons.Default.AttachMoney,
                accent = SteamPositiveGreen
            )
            KpiCard(
                modifier = Modifier.weight(1f),
                title = "今日退款",
                value = sales?.let { "${it.returnedUnits} 份" } ?: "--",
                subtitle = sales?.let { "数据源: ${it.source}" } ?: "等待后台数据",
                icon = Icons.AutoMirrored.Filled.Undo,
                accent = SteamWarningAmber
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val revVal = when {
                telemetry.dailyHistory.isNotEmpty() -> "¥${String.format(Locale.US, "%.0f", estTakeCny)}"
                telemetry.lifetimeGrossUsd != null -> "\$${String.format(Locale.US, "%.0f", telemetry.lifetimeGrossUsd)}"
                else -> "--"
            }
            val revSub = when {
                telemetry.dailyHistory.isNotEmpty() -> {
                    val lifeStr = telemetry.lifetimeGrossUsd?.let { " · 生涯\$${it.toInt()}" } ?: ""
                    "到手\$${String.format(Locale.US, "%.2f", estTakeUsd)}$lifeStr"
                }
                telemetry.lifetimeGrossUsd != null -> "Steamworks 生涯毛收入"
                else -> "配置财务Key自动估算"
            }
            KpiCard(
                modifier = Modifier.weight(1f),
                title = "预估到手 (扣${cfg.steamCutPercent}%)",
                value = revVal,
                subtitle = revSub,
                icon = Icons.Default.Paid,
                accent = SteamPositiveGreen
            )

            KpiCard(
                modifier = Modifier.weight(1f),
                title = "当前同时在线",
                value = ccu?.let { "${it.currentPlayers} 人" } ?: "--",
                subtitle = ccu?.let { "监控峰值: ${it.peakPlayers} 人" } ?: "公开接口 · 每${cfg.publicPollMinutes}分",
                icon = Icons.Default.Groups,
                accent = SteamPrimaryBlue
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val rateText = if (reviews != null && reviews.totalReviews > 0) {
                val pct = (reviews.totalPositive * 100.0 / reviews.totalReviews)
                "${String.format(Locale.US, "%.1f", pct)}%"
            } else if (reviews != null) {
                "0 条"
            } else {
                "--"
            }
            KpiCard(
                modifier = Modifier.weight(1f),
                title = "商店好评率",
                value = rateText,
                subtitle = reviews?.let {
                    "👍 ${it.totalPositive} · 👎 ${it.totalNegative}"
                } ?: "公开评测接口",
                icon = Icons.Default.ThumbUp,
                accent = SteamPositiveGreen
            )

            KpiCard(
                modifier = Modifier.weight(1f),
                title = "近7日愿望单",
                value = if (wl7.isNotEmpty()) "+$wlAdds7" else "--",
                subtitle = if (wl7.isNotEmpty()) "转化购买 $wlBuys7 · 删除 ${wl7.sumOf { it.deletes }}" else "需财务Key同步",
                icon = Icons.Default.Favorite,
                accent = SteamWarningAmber
            )
        }
    }
}

@Composable
private fun SyncLogsCard(
    logs: List<SyncLogEntry>,
    expanded: Boolean,
    onToggleExpand: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = SteamSurfaceDark),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "后台自动同步日志 (${logs.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    val latest = logs.firstOrNull()
                    if (latest != null) {
                        Text(
                            text = "${formatClock(latest.timestampMillis)} [${latest.trigger}] ${latest.summary}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (latest.success) SteamPositiveGreen else SteamWarningAmber,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        Text(
                            text = "尚未记录自动唤醒日志",
                            style = MaterialTheme.typography.labelSmall,
                            color = SteamTextMuted
                        )
                    }
                }
                TextButton(onClick = onToggleExpand) {
                    Text(if (expanded) "收起" else "展开")
                    Icon(
                        if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            if (expanded && logs.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    logs.forEach { log ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${formatTime(log.timestampMillis)} [${log.trigger}]",
                                style = MaterialTheme.typography.labelSmall,
                                color = SteamPrimaryBlue
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = log.summary,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (log.success) SteamTextPrimary else SteamErrorRed,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun KpiCard(
    modifier: Modifier = Modifier,
    title: String,
    value: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = SteamSurfaceHigh),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(title, style = MaterialTheme.typography.labelMedium, color = SteamTextMuted)
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = SteamTextPrimary
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = SteamTextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun AlertTimelineCard(alert: AlertEvent) {
    val (icon, color) = when (alert.type) {
        AlertType.SALE -> Icons.Default.AttachMoney to SteamPositiveGreen
        AlertType.REFUND -> Icons.AutoMirrored.Filled.Undo to SteamWarningAmber
        AlertType.REVIEW_POSITIVE -> Icons.Default.ThumbUp to SteamPositiveGreen
        AlertType.REVIEW_NEGATIVE -> Icons.Default.ThumbDown to SteamErrorRed
        AlertType.CCU_PEAK, AlertType.CCU_SPIKE -> Icons.AutoMirrored.Filled.TrendingUp to SteamPrimaryBlue
        AlertType.WISHLIST -> Icons.Default.Favorite to SteamWarningAmber
        AlertType.DISCUSSION -> Icons.Default.Forum to SteamPrimaryBlue
        AlertType.MILESTONE -> Icons.Default.EmojiEvents to SteamPositiveGreen
        AlertType.DAILY_DIGEST -> Icons.Default.Summarize to SteamPrimaryBlue
        AlertType.SESSION_EXPIRED, AlertType.ERROR -> Icons.Default.Warning to SteamErrorRed
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = SteamSurfaceDark),
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(color.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = alert.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = SteamTextPrimary,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = formatTime(alert.timestampMillis),
                        style = MaterialTheme.typography.labelSmall,
                        color = SteamTextMuted
                    )
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    text = alert.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = SteamTextMuted
                )
            }
        }
    }
}

@Composable
private fun DiscountCountdownCard(
    initialFormatted: String,
    finalFormatted: String,
    discountPercent: Int,
    discountEndTimestamp: Long?
) {
    val countdownText = remember(discountEndTimestamp) {
        if (discountEndTimestamp == null || discountEndTimestamp <= 0L) {
            "促销进行中"
        } else {
            val remainSec = discountEndTimestamp - (System.currentTimeMillis() / 1000L)
            if (remainSec <= 0L) {
                "折扣即将结束"
            } else {
                val days = remainSec / 86400L
                val hours = (remainSec % 86400L) / 3600L
                val mins = (remainSec % 3600L) / 60L
                when {
                    days > 0 -> "距离结束还剩 ${days}天${hours}小时"
                    hours > 0 -> "距离结束还剩 ${hours}小时${mins}分"
                    else -> "距离结束还剩 ${mins}分钟"
                }
            }
        }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = SteamCardHighlight),
        shape = RoundedCornerShape(14.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.LocalOffer, null, tint = SteamPositiveGreen, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(
                        text = "商店促销中 -$discountPercent% · $finalFormatted（原价 $initialFormatted）",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = SteamPositiveGreen
                    )
                    Text(
                        text = countdownText,
                        style = MaterialTheme.typography.labelSmall,
                        color = SteamTextPrimary
                    )
                }
            }
        }
    }
}

@Composable
private fun MilestonesProgressCard(state: MonitorState) {
    val telemetry = state.activeTelemetry()
    val cfg = state.config
    val netUnits = telemetry.dailyHistory.sumOf { it.netUnits }.coerceAtLeast(0)
    val estTakeCny = (telemetry.dailyHistory.sumOf { it.netRevenueUsd } *
        (1.0 - cfg.steamCutPercent / 100.0) * cfg.usdToCnyRate).coerceAtLeast(0.0)
    val reviewsCount = telemetry.reviews?.totalReviews ?: 0

    Card(
        colors = CardDefaults.cardColors(containerColor = SteamSurfaceDark),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.EmojiEvents, null, tint = SteamWarningAmber, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("目标与里程碑进度", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            }

            MilestoneBar(
                label = "累计净销量",
                currentText = "$netUnits / ${cfg.targetUnits} 份",
                progress = (netUnits.toFloat() / cfg.targetUnits.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f),
                color = SteamPrimaryBlue
            )
            MilestoneBar(
                label = "回本 / 收入目标",
                currentText = "¥${estTakeCny.toInt()} / ¥${cfg.targetRevenueCny.toInt()}",
                progress = (estTakeCny.toFloat() / cfg.targetRevenueCny.coerceAtLeast(1.0).toFloat()).coerceIn(0f, 1f),
                color = SteamPositiveGreen
            )
            MilestoneBar(
                label = if (reviewsCount < 10) "评测进度（满10条解锁评分）" else "评测数量目标",
                currentText = "$reviewsCount / ${cfg.targetReviews} 条",
                progress = (reviewsCount.toFloat() / cfg.targetReviews.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f),
                color = SteamWarningAmber
            )
        }
    }
}

@Composable
private fun MilestoneBar(
    label: String,
    currentText: String,
    progress: Float,
    color: Color
) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = SteamTextMuted)
            Text(
                "$currentText (${(progress * 100).toInt()}%)",
                style = MaterialTheme.typography.labelSmall,
                color = color
            )
        }
        Spacer(Modifier.height(3.dp))
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp)),
            color = color
        )
    }
}

private fun formatTime(millis: Long): String {
    return SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(millis))
}

private fun formatClock(millis: Long): String {
    return SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(millis))
}
