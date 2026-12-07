package com.steampulse.monitor.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.steampulse.monitor.data.model.DailySalesRecord
import com.steampulse.monitor.data.model.MonitorState
import com.steampulse.monitor.data.model.WishlistDayRecord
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

private enum class HistorySubTab(val label: String) {
    SALES("销量收入"),
    WISHLIST("愿望单"),
    COUNTRIES("国家分布")
}

private enum class DateRangeFilter(val label: String, val days: Int?) {
    DAYS_7("近7天", 7),
    DAYS_30("近30天", 30),
    ALL("全部", null)
}

@Composable
fun HistoryScreen(
    state: MonitorState,
    onSyncFinancialNow: () -> Unit,
    onForceResyncFinancial: () -> Unit,
    onSyncWishlistsNow: () -> Unit,
    onExportSalesCsv: (List<DailySalesRecord>) -> Unit,
    onExportWishlistCsv: (List<WishlistDayRecord>) -> Unit,
    onShareReportImage: (List<DailySalesRecord>, String) -> Unit,
    onNavigateToSettings: () -> Unit
) {
    val telemetry = state.activeTelemetry()
    var subTab by remember { mutableIntStateOf(0) }
    var rangeFilter by remember { mutableStateOf(DateRangeFilter.DAYS_30) }
    var chartShowRevenue by remember { mutableStateOf(false) }

    val filteredSales = remember(telemetry.dailyHistory, rangeFilter) {
        val days = rangeFilter.days
        if (days == null) telemetry.dailyHistory else telemetry.dailyHistory.take(days)
    }

    val filteredWishlist = remember(telemetry.wishlistHistory, rangeFilter) {
        val days = rangeFilter.days
        if (days == null) telemetry.wishlistHistory else telemetry.wishlistHistory.take(days)
    }

    val countryTotals = remember(filteredSales) {
        val map = mutableMapOf<String, Int>()
        for (rec in filteredSales) {
            for ((code, count) in rec.topCountries) {
                if (count > 0) {
                    map[code] = (map[code] ?: 0) + count
                }
            }
        }
        map.entries.sortedByDescending { it.value }.take(12)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        SecondaryTabRow(
            selectedTabIndex = subTab,
            containerColor = SteamSurfaceDark
        ) {
            HistorySubTab.entries.forEachIndexed { idx, tab ->
                Tab(
                    selected = subTab == idx,
                    onClick = { subTab = idx },
                    text = { Text(tab.label) }
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = SteamSurfaceDark),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${state.config.gameName.ifBlank { "SteamPulse" }} · 报表分析",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                val syncTime = maxOf(
                                    telemetry.financialLastSyncMillis,
                                    telemetry.wishlistLastSyncMillis
                                )
                                val syncInfo = if (syncTime > 0L) {
                                    val fmt = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
                                    "上次同步：${fmt.format(Date(syncTime))}"
                                } else {
                                    "官方财务 & 愿望单数据按天结算"
                                }
                                Text(syncInfo, style = MaterialTheme.typography.bodySmall, color = SteamTextMuted)
                            }

                            if (state.hasFinancialApiKey) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    OutlinedButton(
                                        onClick = {
                                            if (subTab == HistorySubTab.WISHLIST.ordinal) {
                                                onSyncWishlistsNow()
                                            } else {
                                                onForceResyncFinancial()
                                            }
                                        },
                                        enabled = !state.isPollingNow,
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                                    ) {
                                        Text(
                                            if (subTab == HistorySubTab.WISHLIST.ordinal) "刷愿望单" else "全量重拉"
                                        )
                                    }
                                    Button(
                                        onClick = onSyncFinancialNow,
                                        enabled = !state.isPollingNow,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                                    ) {
                                        if (state.isPollingNow) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp
                                            )
                                        } else {
                                            Icon(
                                                Icons.Default.Sync,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                        Spacer(Modifier.width(4.dp))
                                        Text("同步")
                                    }
                                }
                            } else {
                                Button(onClick = onNavigateToSettings) {
                                    Text("配置 Key")
                                }
                            }
                        }

                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            DateRangeFilter.entries.forEach { rf ->
                                FilterChip(
                                    selected = rangeFilter == rf,
                                    onClick = { rangeFilter = rf },
                                    label = { Text(rf.label) }
                                )
                            }
                        }

                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    if (subTab == HistorySubTab.WISHLIST.ordinal) {
                                        onExportWishlistCsv(filteredWishlist)
                                    } else {
                                        onExportSalesCsv(filteredSales)
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.Default.Download, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("导出 CSV", style = MaterialTheme.typography.labelMedium)
                            }
                            OutlinedButton(
                                onClick = { onShareReportImage(filteredSales, rangeFilter.label) },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.Default.Share, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("分享战报长图", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }

            when (HistorySubTab.entries[subTab]) {
                HistorySubTab.SALES -> {
                    if (filteredSales.isNotEmpty()) {
                        item {
                            FinancialSummaryCard(
                                records = filteredSales,
                                lifetimeGrossUsd = telemetry.lifetimeGrossUsd,
                                usdToCnyRate = state.config.usdToCnyRate,
                                steamCutPercent = state.config.steamCutPercent
                            )
                        }

                        item {
                            val chartRecords = filteredSales.take(14).reversed()
                            Card(
                                colors = CardDefaults.cardColors(containerColor = SteamSurfaceHigh),
                                shape = RoundedCornerShape(16.dp)
                            ) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = if (chartShowRevenue) {
                                                "近 ${chartRecords.size} 日毛收入 (\$)"
                                            } else {
                                                "近 ${chartRecords.size} 日净销量趋势"
                                            },
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            FilterChip(
                                                selected = !chartShowRevenue,
                                                onClick = { chartShowRevenue = false },
                                                label = { Text("销量") }
                                            )
                                            FilterChip(
                                                selected = chartShowRevenue,
                                                onClick = { chartShowRevenue = true },
                                                label = { Text("收入$") }
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(10.dp))
                                    DailySalesBarChart(
                                        records = chartRecords,
                                        showRevenue = chartShowRevenue
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            chartRecords.first().date,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = SteamTextMuted
                                        )
                                        val peakStr = if (chartShowRevenue) {
                                            "峰值 \$${String.format(Locale.US, "%.2f", chartRecords.maxOf { maxOf(0.0, it.grossRevenueUsd) })}"
                                        } else {
                                            "峰值 ${chartRecords.maxOf { maxOf(0, it.netUnits) }} 份/日"
                                        }
                                        Text(
                                            peakStr,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = SteamPrimaryBlue
                                        )
                                        Text(
                                            chartRecords.last().date,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = SteamTextMuted
                                        )
                                    }
                                }
                            }
                        }

                        items(filteredSales, key = { it.date }) { record ->
                            DailyRecordCard(record = record)
                        }
                    } else {
                        item {
                            EmptyStateCard(
                                text = if (state.hasFinancialApiKey) {
                                    "点击上方「同步」即可拉取 Steamworks Financial API 每日净销量与收入报表。"
                                } else {
                                    "尚未配置 Financial Web API Key。请在「设置」中填入 Steamworks Financial API Group 生成的专属 Key。"
                                }
                            )
                        }
                    }
                }

                HistorySubTab.WISHLIST -> {
                    if (filteredWishlist.isNotEmpty()) {
                        item {
                            WishlistSummaryCard(records = filteredWishlist)
                        }
                        item {
                            val chartList = filteredWishlist.take(14).reversed()
                            Card(
                                colors = CardDefaults.cardColors(containerColor = SteamSurfaceHigh),
                                shape = RoundedCornerShape(16.dp)
                            ) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    Text(
                                        "近 ${chartList.size} 日愿望单净增趋势",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Spacer(Modifier.height(12.dp))
                                    WishlistBarChart(records = chartList)
                                    Spacer(Modifier.height(8.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(chartList.first().date, style = MaterialTheme.typography.labelSmall, color = SteamTextMuted)
                                        Text(
                                            "单日最高 +${chartList.maxOf { it.adds }}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = SteamWarningAmber
                                        )
                                        Text(chartList.last().date, style = MaterialTheme.typography.labelSmall, color = SteamTextMuted)
                                    }
                                }
                            }
                        }
                        items(filteredWishlist, key = { it.date }) { rec ->
                            WishlistDayCard(record = rec)
                        }
                    } else {
                        item {
                            EmptyStateCard(
                                text = if (state.hasFinancialApiKey) {
                                    "点击上方「刷愿望单」或「同步」拉取最近 14 天的愿望单增删与转化购买数据。"
                                } else {
                                    "尚未配置 Financial Web API Key，无法拉取愿望单报表。"
                                }
                            )
                        }
                    }
                }

                HistorySubTab.COUNTRIES -> {
                    if (countryTotals.isNotEmpty()) {
                        item {
                            CountryBreakdownCard(entries = countryTotals)
                        }
                    } else {
                        item {
                            EmptyStateCard(text = "当前时间区间内暂无地区销量分布数据。")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FinancialSummaryCard(
    records: List<DailySalesRecord>,
    lifetimeGrossUsd: Double?,
    usdToCnyRate: Double,
    steamCutPercent: Int
) {
    val grossUnits = records.sumOf { it.grossUnits }
    val returnedUnits = records.sumOf { it.returnedUnits }
    val netUnits = records.sumOf { it.netUnits }
    val grossUsd = records.sumOf { it.grossRevenueUsd }
    val netUsd = records.sumOf { it.netRevenueUsd }
    val estTakeUsd = netUsd * (1.0 - steamCutPercent / 100.0)
    val estTakeCny = estTakeUsd * usdToCnyRate

    Card(
        colors = CardDefaults.cardColors(containerColor = SteamSurfaceHigh),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("区间财务汇总 (${records.size} 天)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                if (lifetimeGrossUsd != null) {
                    Text(
                        "生涯毛收入 \$${String.format(Locale.US, "%.2f", lifetimeGrossUsd)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = SteamPrimaryBlue
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Text("预估到手 (扣$steamCutPercent%)", style = MaterialTheme.typography.labelSmall, color = SteamTextMuted)
                    Text(
                        "¥${String.format(Locale.US, "%.2f", estTakeCny)}",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = SteamPositiveGreen
                    )
                    Text(
                        "\$${String.format(Locale.US, "%.2f", estTakeUsd)} (汇率 $usdToCnyRate)",
                        style = MaterialTheme.typography.labelSmall,
                        color = SteamTextMuted
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("净售 $netUnits 份 (退 $returnedUnits / 总 $grossUnits)", style = MaterialTheme.typography.bodySmall, color = SteamTextPrimary)
                    Spacer(Modifier.height(4.dp))
                    Text("毛收入 \$${String.format(Locale.US, "%.2f", grossUsd)}", style = MaterialTheme.typography.bodySmall, color = SteamPrimaryBlue)
                    Text("Steam 净收 \$${String.format(Locale.US, "%.2f", netUsd)}", style = MaterialTheme.typography.bodySmall, color = SteamTextMuted)
                }
            }
        }
    }
}

@Composable
private fun WishlistSummaryCard(records: List<WishlistDayRecord>) {
    val adds = records.sumOf { it.adds }
    val deletes = records.sumOf { it.deletes }
    val purchases = records.sumOf { it.purchases }
    val netAdds = adds - deletes
    val win = records.sumOf { it.addsWindows }
    val mac = records.sumOf { it.addsMac }
    val linux = records.sumOf { it.addsLinux }

    Card(
        colors = CardDefaults.cardColors(containerColor = SteamSurfaceHigh),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("愿望单汇总 (${records.size} 天)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("新增 +$adds", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = SteamPositiveGreen)
                Text("净增 ${if (netAdds >= 0) "+$netAdds" else "$netAdds"}", style = MaterialTheme.typography.bodyMedium, color = SteamPrimaryBlue)
                Text("购买转化 $purchases", style = MaterialTheme.typography.bodyMedium, color = SteamWarningAmber)
                Text("删除 $deletes", style = MaterialTheme.typography.bodyMedium, color = SteamTextMuted)
            }
            if (win + mac + linux > 0) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "新增平台占比：Windows $win · macOS $mac · Linux/SteamOS $linux",
                    style = MaterialTheme.typography.labelSmall,
                    color = SteamTextMuted
                )
            }
        }
    }
}

@Composable
private fun CountryBreakdownCard(entries: List<Map.Entry<String, Int>>) {
    val total = entries.sumOf { it.value }.coerceAtLeast(1)
    val maxVal = entries.maxOf { it.value }.coerceAtLeast(1)

    Card(
        colors = CardDefaults.cardColors(containerColor = SteamSurfaceDark),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("地区净销量 Top ${entries.size}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            entries.forEach { (code, count) ->
                val pct = count * 100.0 / total
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(code, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            "$count 份 (${String.format(Locale.US, "%.1f", pct)}%)",
                            style = MaterialTheme.typography.bodySmall,
                            color = SteamPrimaryBlue
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { count.toFloat() / maxVal.toFloat() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp),
                        color = SteamPositiveGreen
                    )
                }
            }
        }
    }
}

@Composable
private fun DailySalesBarChart(records: List<DailySalesRecord>, showRevenue: Boolean) {
    val maxVal = if (showRevenue) {
        records.maxOfOrNull { maxOf(0.0, it.grossRevenueUsd) }?.coerceAtLeast(1.0) ?: 1.0
    } else {
        records.maxOfOrNull { maxOf(0, it.netUnits) }?.coerceAtLeast(1)?.toDouble() ?: 1.0
    }

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(140.dp)
    ) {
        val count = records.size
        if (count == 0) return@Canvas
        val spacing = 8.dp.toPx()
        val barWidth = ((size.width - spacing * (count - 1)) / count).coerceAtLeast(6f)
        val corner = CornerRadius(4.dp.toPx(), 4.dp.toPx())

        records.forEachIndexed { idx, rec ->
            val v = if (showRevenue) maxOf(0.0, rec.grossRevenueUsd) else maxOf(0, rec.netUnits).toDouble()
            val ratio = (v / maxVal).toFloat()
            val barHeight = (size.height * ratio).coerceAtLeast(if (v > 0.0) 6f else 2f)
            val left = idx * (barWidth + spacing)
            val top = size.height - barHeight
            drawRoundRect(
                color = if (idx == count - 1) SteamPositiveGreen else SteamPrimaryBlue,
                topLeft = Offset(left, top),
                size = Size(barWidth, barHeight),
                cornerRadius = corner
            )
        }
    }
}

@Composable
private fun WishlistBarChart(records: List<WishlistDayRecord>) {
    val maxAdds = records.maxOfOrNull { maxOf(0, it.adds) }?.coerceAtLeast(1) ?: 1

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(130.dp)
    ) {
        val count = records.size
        if (count == 0) return@Canvas
        val spacing = 8.dp.toPx()
        val barWidth = ((size.width - spacing * (count - 1)) / count).coerceAtLeast(6f)
        val corner = CornerRadius(4.dp.toPx(), 4.dp.toPx())

        records.forEachIndexed { idx, rec ->
            val ratio = rec.adds.coerceAtLeast(0).toFloat() / maxAdds.toFloat()
            val barHeight = (size.height * ratio).coerceAtLeast(if (rec.adds > 0) 6f else 2f)
            val left = idx * (barWidth + spacing)
            val top = size.height - barHeight
            drawRoundRect(
                color = if (idx == count - 1) SteamWarningAmber else SteamPositiveGreen,
                topLeft = Offset(left, top),
                size = Size(barWidth, barHeight),
                cornerRadius = corner
            )
        }
    }
}

@Composable
private fun DailyRecordCard(record: DailySalesRecord) {
    Card(
        colors = CardDefaults.cardColors(containerColor = SteamSurfaceDark),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = record.date,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = SteamTextPrimary
                )
                Text(
                    text = "净收入 \$${String.format(Locale.US, "%.2f", record.netRevenueUsd)}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = SteamPositiveGreen
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    "总售 ${record.grossUnits} 份",
                    style = MaterialTheme.typography.bodySmall,
                    color = SteamPrimaryBlue
                )
                Text(
                    "退款 ${record.returnedUnits} 份",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (record.returnedUnits > 0) SteamWarningAmber else SteamTextMuted
                )
                Text(
                    "净售 ${record.netUnits} 份",
                    style = MaterialTheme.typography.bodySmall,
                    color = SteamTextPrimary
                )
                Text(
                    "毛收入 \$${String.format(Locale.US, "%.2f", record.grossRevenueUsd)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = SteamTextMuted
                )
            }
            if (record.topCountries.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                val countries = record.topCountries.entries.joinToString(" · ") { "${it.key}: ${it.value}" }
                Text(
                    text = "主要地区：$countries",
                    style = MaterialTheme.typography.labelSmall,
                    color = SteamTextMuted
                )
            }
        }
    }
}

@Composable
private fun WishlistDayCard(record: WishlistDayRecord) {
    Card(
        colors = CardDefaults.cardColors(containerColor = SteamSurfaceDark),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(record.date, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                val net = record.adds - record.deletes
                Text(
                    text = "净增 ${if (net >= 0) "+$net" else "$net"}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (net >= 0) SteamPositiveGreen else SteamWarningAmber
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("新增 +${record.adds}", style = MaterialTheme.typography.bodySmall, color = SteamPositiveGreen)
                Text("购买 ${record.purchases}", style = MaterialTheme.typography.bodySmall, color = SteamPrimaryBlue)
                Text("礼物 ${record.gifts}", style = MaterialTheme.typography.bodySmall, color = SteamTextPrimary)
                Text("删除 ${record.deletes}", style = MaterialTheme.typography.bodySmall, color = SteamTextMuted)
            }
            if (record.topCountries.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                val countries = record.topCountries.entries.joinToString(" · ") { "${it.key}: +${it.value}" }
                Text("新增地区：$countries", style = MaterialTheme.typography.labelSmall, color = SteamTextMuted)
            }
        }
    }
}

@Composable
private fun EmptyStateCard(text: String) {
    Surface(
        color = SteamSurfaceDark,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = SteamTextMuted,
            modifier = Modifier.padding(16.dp)
        )
    }
}
