package com.steampulse.monitor.ui.screens

import android.Manifest
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.steampulse.monitor.data.model.AppConfig
import com.steampulse.monitor.data.model.MonitorState
import com.steampulse.monitor.service.NotificationHelper
import com.steampulse.monitor.ui.theme.SteamPositiveGreen
import com.steampulse.monitor.ui.theme.SteamPrimaryBlue
import com.steampulse.monitor.ui.theme.SteamSurfaceDark
import com.steampulse.monitor.ui.theme.SteamSurfaceHigh
import com.steampulse.monitor.ui.theme.SteamTextMuted
import com.steampulse.monitor.ui.theme.SteamWarningAmber
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    state: MonitorState,
    initialApiKey: String,
    isTestingKey: Boolean,
    onAddOrSaveGame: (appIdText: String, gameName: String) -> Unit,
    onSwitchGame: (Long) -> Unit,
    onRemoveGame: (Long) -> Unit,
    onFetchGameName: (appIdText: String, onResolved: (String) -> Unit) -> Unit,
    onUpdateCurrencySettings: (rateText: String, cutText: String) -> Unit,
    onUpdateMilestoneTargets: (unitsText: String, revenueCnyText: String, reviewsText: String) -> Unit,
    onSendDailyDigestPreview: () -> Unit,
    onSaveApiKey: (String) -> Unit,
    onTestApiKey: (String) -> Unit,
    onUpdateConfig: ((AppConfig) -> AppConfig) -> Unit,
    onRequestNotificationPermission: () -> Unit
) {
    val context = LocalContext.current
    val games = state.config.effectiveGames()

    var appIdInput by remember { mutableStateOf("") }
    var gameNameInput by remember { mutableStateOf("") }
    var apiKeyInput by remember(initialApiKey) { mutableStateOf(initialApiKey) }
    var showApiKey by remember { mutableStateOf(false) }

    var rateInput by remember(state.config.usdToCnyRate) {
        mutableStateOf(state.config.usdToCnyRate.toString())
    }
    var cutInput by remember(state.config.steamCutPercent) {
        mutableStateOf(state.config.steamCutPercent.toString())
    }
    var targetUnitsInput by remember(state.config.targetUnits) {
        mutableStateOf(state.config.targetUnits.toString())
    }
    var targetRevInput by remember(state.config.targetRevenueCny) {
        mutableStateOf(state.config.targetRevenueCny.toInt().toString())
    }
    var targetReviewsInput by remember(state.config.targetReviews) {
        mutableStateOf(state.config.targetReviews.toString())
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionCard(title = "1. 多游戏监控管理 (${games.size})") {
                if (games.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        games.forEach { g ->
                            val isActive = g.appId == state.config.appId
                            Surface(
                                color = SteamSurfaceHigh,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = g.gameName.ifBlank { "App ${g.appId}" },
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isActive) SteamPositiveGreen else SteamPrimaryBlue
                                        )
                                        Text(
                                            text = "AppID: ${g.appId}${if (isActive) " · 当前展示" else ""}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = SteamTextMuted
                                        )
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (!isActive) {
                                            FilledTonalButton(
                                                onClick = { onSwitchGame(g.appId) },
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                            ) {
                                                Text("切换", style = MaterialTheme.typography.labelSmall)
                                            }
                                        }
                                        if (games.size > 1) {
                                            IconButton(onClick = { onRemoveGame(g.appId) }) {
                                                Icon(
                                                    Icons.Default.Delete,
                                                    contentDescription = "删除",
                                                    tint = SteamTextMuted,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }

                OutlinedTextField(
                    value = appIdInput,
                    onValueChange = { appIdInput = it.filter { ch -> ch.isDigit() } },
                    label = { Text("添加游戏 Steam AppID（如本体或 Demo）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = gameNameInput,
                    onValueChange = { gameNameInput = it },
                    label = { Text("游戏名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            onFetchGameName(appIdInput) { resolved -> gameNameInput = resolved }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("自动获取游戏名")
                    }
                    Button(
                        onClick = {
                            onAddOrSaveGame(appIdInput, gameNameInput)
                            appIdInput = ""
                            gameNameInput = ""
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("添加并切换")
                    }
                }
            }
        }

        item {
            SectionCard(title = "2. 收入估算与汇率换算") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = rateInput,
                        onValueChange = { rateInput = it },
                        label = { Text("USD→CNY 汇率") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = cutInput,
                        onValueChange = { cutInput = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Steam 分成 %") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { onUpdateCurrencySettings(rateInput, cutInput) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("保存换算参数")
                }
            }
        }

        item {
            SectionCard(title = "3. 官方 Financial Web API（历史明细与愿望单）") {
                Text(
                    text = "在 Steamworks 网页后台 →「管理组 (Manage Groups)」创建一个 Financial API 组并生成专属 Key（仅具有财务只读权限，支持每日销量与愿望单报表）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = SteamTextMuted
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = apiKeyInput,
                    onValueChange = { apiKeyInput = it },
                    label = { Text("Financial Web API Key") },
                    singleLine = true,
                    visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showApiKey = !showApiKey }) {
                            Icon(
                                if (showApiKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = "切换显示"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { onTestApiKey(apiKeyInput) },
                        enabled = !isTestingKey,
                        modifier = Modifier.weight(1f)
                    ) {
                        if (isTestingKey) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(6.dp))
                        }
                        Text("测试连接")
                    }
                    Button(
                        onClick = { onSaveApiKey(apiKeyInput) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("加密保存 Key")
                    }
                }
            }
        }

        item {
            SectionCard(title = "4. 轮询频率") {
                Text(
                    "Steamworks 后台销量刷新间隔：${state.config.portalPollMinutes} 分钟",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SteamPrimaryBlue
                )
                Slider(
                    value = state.config.portalPollMinutes.toFloat(),
                    onValueChange = { v ->
                        val stepped = ((v / 5f).roundToInt() * 5).coerceIn(10, 60)
                        onUpdateConfig { it.copy(portalPollMinutes = stepped) }
                    },
                    valueRange = 10f..60f,
                    steps = 9
                )

                Spacer(Modifier.height(8.dp))

                Text(
                    "公开数据（在线人数 CCU & 新评测）刷新：${state.config.publicPollMinutes} 分钟",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SteamPrimaryBlue
                )
                Slider(
                    value = state.config.publicPollMinutes.toFloat(),
                    onValueChange = { v ->
                        val mins = v.roundToInt().coerceIn(1, 30)
                        onUpdateConfig { it.copy(publicPollMinutes = mins) }
                    },
                    valueRange = 1f..30f
                )
            }
        }

        item {
            SectionCard(title = "5. 通知事件开关") {
                ToggleRow(
                    label = "销量新增提醒（系统默认通知音）",
                    checked = state.config.notifySales,
                    onCheckedChange = { c -> onUpdateConfig { it.copy(notifySales = c) } }
                )
                ToggleRow(
                    label = "退款新增提醒",
                    checked = state.config.notifyRefunds,
                    onCheckedChange = { c -> onUpdateConfig { it.copy(notifyRefunds = c) } }
                )
                ToggleRow(
                    label = "新玩家评测提醒（好评/差评）",
                    checked = state.config.notifyReviews,
                    onCheckedChange = { c -> onUpdateConfig { it.copy(notifyReviews = c) } }
                )
                ToggleRow(
                    label = "愿望单新增提醒",
                    checked = state.config.notifyWishlist,
                    onCheckedChange = { c -> onUpdateConfig { it.copy(notifyWishlist = c) } }
                )
                ToggleRow(
                    label = "社区讨论区新帖 / 回复提醒",
                    checked = state.config.notifyDiscussions,
                    onCheckedChange = { c -> onUpdateConfig { it.copy(notifyDiscussions = c) } }
                )
                ToggleRow(
                    label = "里程碑达成庆祝提醒",
                    checked = state.config.notifyMilestones,
                    onCheckedChange = { c -> onUpdateConfig { it.copy(notifyMilestones = c) } }
                )
                ToggleRow(
                    label = "同时在线破新高 / 突增提醒",
                    checked = state.config.notifyCcu,
                    onCheckedChange = { c -> onUpdateConfig { it.copy(notifyCcu = c) } }
                )
                if (state.config.notifyCcu) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "在线突增阈值：+${state.config.ccuSpikeThreshold} 人",
                        style = MaterialTheme.typography.bodySmall,
                        color = SteamTextMuted
                    )
                    Slider(
                        value = state.config.ccuSpikeThreshold.toFloat(),
                        onValueChange = { v ->
                            val th = ((v / 5f).roundToInt() * 5).coerceIn(5, 100)
                            onUpdateConfig { it.copy(ccuSpikeThreshold = th) }
                        },
                        valueRange = 5f..100f
                    )
                }
            }
        }

        item {
            SectionCard(title = "6. 每日定时战报 & 里程碑目标") {
                ToggleRow(
                    label = "开启每日定时战报推送",
                    checked = state.config.dailyDigestEnabled,
                    onCheckedChange = { c -> onUpdateConfig { it.copy(dailyDigestEnabled = c) } }
                )
                if (state.config.dailyDigestEnabled) {
                    Text(
                        text = "推送时间：每天 ${String.format(java.util.Locale.US, "%02d:%02d", state.config.dailyDigestHour, state.config.dailyDigestMinute)}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = SteamPrimaryBlue
                    )
                    Slider(
                        value = state.config.dailyDigestHour.toFloat(),
                        onValueChange = { v ->
                            val h = v.roundToInt().coerceIn(0, 23)
                            onUpdateConfig { it.copy(dailyDigestHour = h, dailyDigestMinute = 0) }
                        },
                        valueRange = 0f..23f
                    )
                    OutlinedButton(
                        onClick = onSendDailyDigestPreview,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("立即发送一次战报预览")
                    }
                    Spacer(Modifier.height(10.dp))
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = targetUnitsInput,
                        onValueChange = { targetUnitsInput = it.filter { ch -> ch.isDigit() } },
                        label = { Text("目标销量") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = targetRevInput,
                        onValueChange = { targetRevInput = it.filter { ch -> ch.isDigit() } },
                        label = { Text("回本目标(¥)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = targetReviewsInput,
                        onValueChange = { targetReviewsInput = it.filter { ch -> ch.isDigit() } },
                        label = { Text("评测目标") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { onUpdateMilestoneTargets(targetUnitsInput, targetRevInput, targetReviewsInput) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("保存里程碑目标")
                }
            }
        }

        item {
            val isBatteryIgnored = remember { checkBatteryOptimizationIgnored(context) }
            val hasNotifPerm = remember(state) { checkNotificationPermission(context) }
            val hasExactAlarm = remember(state) { checkExactAlarmPermission(context) }

            SectionCard(title = "7. 后台保活与系统权限") {
                ToggleRow(
                    label = "手机重启后自动恢复监控",
                    checked = state.config.autoStartOnBoot,
                    onCheckedChange = { c -> onUpdateConfig { it.copy(autoStartOnBoot = c) } }
                )
                Spacer(Modifier.height(8.dp))

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (hasNotifPerm) "通知权限：已授权" else "通知权限：未授权（无法弹窗）",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (hasNotifPerm) SteamPositiveGreen else SteamWarningAmber
                        )
                        if (!hasNotifPerm) {
                            FilledTonalButton(onClick = onRequestNotificationPermission) {
                                Icon(Icons.Default.Notifications, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("去授权")
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { requestIgnoreBatteryOptimizations(context) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.BatteryChargingFull, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (isBatteryIgnored) "电池已放行" else "电池放行", style = MaterialTheme.typography.labelMedium)
                    }

                    OutlinedButton(
                        onClick = { openExactAlarmSettings(context) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Alarm, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (hasExactAlarm) "精确闹钟已开" else "开启精确闹钟", style = MaterialTheme.typography.labelMedium)
                    }
                }
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = { openSalesChannelSettings(context) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.MusicNote, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("自定义销量通知铃声 / 横幅")
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "已启用 AlarmManager + WorkManager 双重后台调度。ColorOS / 国产手机若仍偶尔被清理，请开启「精确闹钟」与系统设置中的「自启动」。",
                    style = MaterialTheme.typography.labelSmall,
                    color = SteamTextMuted
                )
            }
        }
    }
}

@Composable
private fun SectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = SteamSurfaceDark),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun ToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

private fun checkNotificationPermission(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    } else {
        true
    }
}

private fun checkBatteryOptimizationIgnored(context: Context): Boolean {
    val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    return pm.isIgnoringBatteryOptimizations(context.packageName)
}

private fun checkExactAlarmPermission(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.canScheduleExactAlarms()
    } else {
        true
    }
}

private fun openExactAlarmSettings(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }
}

private fun requestIgnoreBatteryOptimizations(context: Context) {
    val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
        data = Uri.parse("package:${context.packageName}")
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }.onFailure {
        val fallback = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(fallback)
    }
}

private fun openSalesChannelSettings(context: Context) {
    val intent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        putExtra(Settings.EXTRA_CHANNEL_ID, NotificationHelper.CHANNEL_SALES)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
}
