package com.steampulse.monitor.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.steampulse.monitor.data.model.DiscussionTopic
import com.steampulse.monitor.data.model.MonitorState
import com.steampulse.monitor.data.model.ReviewItem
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

private enum class ReviewFilter(val label: String) {
    ALL("全部"),
    POSITIVE("好评"),
    NEGATIVE("差评"),
    CHINESE("中文")
}

@Composable
fun ReviewsScreen(
    state: MonitorState,
    translatedReviews: Map<String, String>,
    translatingIds: Set<String>,
    onRefreshReviews: () -> Unit,
    onRefreshDiscussions: () -> Unit,
    onTranslateReview: (id: String, text: String) -> Unit
) {
    val context = LocalContext.current
    val telemetry = state.activeTelemetry()
    val summary = telemetry.reviews
    val discussions = telemetry.discussions
    var subTab by remember { mutableIntStateOf(0) }
    var selectedFilter by remember { mutableStateOf(ReviewFilter.ALL) }

    val filteredReviews = remember(summary, selectedFilter) {
        val list = summary?.recentReviews.orEmpty()
        when (selectedFilter) {
            ReviewFilter.ALL -> list
            ReviewFilter.POSITIVE -> list.filter { it.votedUp }
            ReviewFilter.NEGATIVE -> list.filter { !it.votedUp }
            ReviewFilter.CHINESE -> list.filter {
                it.language.contains("chinese", ignoreCase = true)
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        SecondaryTabRow(
            selectedTabIndex = subTab,
            containerColor = SteamSurfaceDark
        ) {
            Tab(
                selected = subTab == 0,
                onClick = { subTab = 0 },
                text = { Text("玩家评测 (${summary?.totalReviews ?: 0})") }
            )
            Tab(
                selected = subTab == 1,
                onClick = { subTab = 1 },
                text = { Text("社区讨论区 (${discussions.size})") }
            )
        }

        if (subTab == 0) {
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
                                        text = "${state.config.gameName.ifBlank { "玩家评测" }} · 评测总览",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    val scoreDesc = summary?.reviewScoreDesc?.ifBlank { "暂无评测" } ?: "尚未同步"
                                    val rate = if (summary != null && summary.totalReviews > 0) {
                                        val pct = summary.totalPositive * 100.0 / summary.totalReviews
                                        "${String.format(Locale.US, "%.1f", pct)}% 好评（👍 ${summary.totalPositive} · 👎 ${summary.totalNegative}）"
                                    } else {
                                        scoreDesc
                                    }
                                    Text(rate, style = MaterialTheme.typography.bodySmall, color = SteamPositiveGreen)
                                }

                                FilledTonalButton(
                                    onClick = onRefreshReviews,
                                    enabled = !state.isPollingNow,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    if (state.isPollingNow) {
                                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                    } else {
                                        Icon(Icons.Default.Refresh, null, modifier = Modifier.size(16.dp))
                                    }
                                    Spacer(Modifier.width(4.dp))
                                    Text("刷新")
                                }
                            }

                            if (state.config.appId > 0L) {
                                Spacer(Modifier.height(10.dp))
                                OutlinedButton(
                                    onClick = {
                                        val url = "https://store.steampowered.com/app/${state.config.appId}/#app_reviews_hash"
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.OpenInNew, null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("在浏览器打开 Steam 评测页", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ReviewFilter.entries.forEach { filter ->
                            FilterChip(
                                selected = selectedFilter == filter,
                                onClick = { selectedFilter = filter },
                                label = { Text(filter.label) }
                            )
                        }
                    }
                }

                if (filteredReviews.isEmpty()) {
                    item {
                        Surface(
                            color = SteamSurfaceDark,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (summary == null) {
                                    "尚未拉取到评测数据，请点击上方「刷新」。"
                                } else if (summary.totalReviews == 0) {
                                    "该游戏当前在 Steam 商店暂无玩家评测，收到第一条评测后会自动推送通知。"
                                } else {
                                    "当前筛选条件下没有匹配的近期评测。"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = SteamTextMuted,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }
                } else {
                    items(filteredReviews, key = { it.recommendationId }) { item ->
                        ReviewDetailCard(
                            item = item,
                            translatedText = translatedReviews[item.recommendationId],
                            isTranslating = translatingIds.contains(item.recommendationId),
                            onTranslate = { onTranslateReview(item.recommendationId, item.reviewText) }
                        )
                    }
                }
            }
        } else {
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
                                        text = "${state.config.gameName.ifBlank { "Steam 社区" }} · 讨论区监控",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "有新帖或玩家新回复时会自动推送通知",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SteamTextMuted
                                    )
                                }
                                FilledTonalButton(
                                    onClick = onRefreshDiscussions,
                                    enabled = !state.isPollingNow,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Icon(Icons.Default.Refresh, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("刷新")
                                }
                            }
                            if (state.config.appId > 0L) {
                                Spacer(Modifier.height(10.dp))
                                OutlinedButton(
                                    onClick = {
                                        val url = "https://steamcommunity.com/app/${state.config.appId}/discussions/"
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.OpenInNew, null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("打开 Steam 社区讨论区", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }

                if (discussions.isEmpty()) {
                    item {
                        Surface(
                            color = SteamSurfaceDark,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "当前社区讨论区暂无帖子，或尚未刷新。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = SteamTextMuted,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }
                } else {
                    items(discussions, key = { it.topicId }) { topic ->
                        DiscussionTopicCard(
                            topic = topic,
                            onClick = {
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(topic.url)))
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReviewDetailCard(
    item: ReviewItem,
    translatedText: String?,
    isTranslating: Boolean,
    onTranslate: () -> Unit
) {
    val accent = if (item.votedUp) SteamPositiveGreen else SteamErrorRed
    val dateStr = if (item.timestampCreated > 0L) {
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
            .format(Date(item.timestampCreated * 1000L))
    } else {
        ""
    }
    val isNonChinese = !item.language.contains("chinese", ignoreCase = true)

    Card(
        colors = CardDefaults.cardColors(containerColor = SteamSurfaceHigh),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (item.votedUp) Icons.Default.ThumbUp else Icons.Default.ThumbDown,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (item.votedUp) "推荐" else "不推荐",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = accent
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "游玩 ${item.playtimeHours}h · ${friendlyLanguage(item.language)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = SteamPrimaryBlue
                    )
                }
                if (dateStr.isNotBlank()) {
                    Text(
                        text = dateStr,
                        style = MaterialTheme.typography.labelSmall,
                        color = SteamTextMuted
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ReviewBadge(
                        text = if (item.steamPurchase) "Steam 购买" else "非Steam激活",
                        color = SteamTextMuted
                    )
                    if (item.refunded) {
                        ReviewBadge(text = "已退款", color = SteamWarningAmber)
                    }
                    if (item.earlyAccess) {
                        ReviewBadge(text = "抢先体验", color = SteamPrimaryBlue)
                    }
                    if (item.votesUp > 0) {
                        ReviewBadge(text = "👍 ${item.votesUp} 有价值", color = SteamPositiveGreen)
                    }
                }
                if (isNonChinese && item.reviewText.isNotBlank() && translatedText == null) {
                    TextButton(
                        onClick = onTranslate,
                        enabled = !isTranslating,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        if (isTranslating) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.Translate, null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("翻译", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = item.reviewText.ifBlank { "（该玩家仅打了评分，未填写文字）" },
                style = MaterialTheme.typography.bodyMedium,
                color = SteamTextPrimary
            )
            if (!translatedText.isNullOrBlank()) {
                Spacer(Modifier.height(8.dp))
                Surface(
                    color = SteamSurfaceDark,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "中文翻译：$translatedText",
                        style = MaterialTheme.typography.bodySmall,
                        color = SteamPrimaryBlue,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun DiscussionTopicCard(
    topic: DiscussionTopic,
    onClick: () -> Unit
) {
    val dateStr = if (topic.lastPostTimestamp > 0L) {
        SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
            .format(Date(topic.lastPostTimestamp * 1000L))
    } else {
        ""
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = SteamSurfaceHigh),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    Icons.Default.Forum,
                    contentDescription = null,
                    tint = SteamPrimaryBlue,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(18.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(
                        text = topic.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = SteamTextPrimary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "发帖：${topic.author}${if (dateStr.isNotBlank()) " · $dateStr" else ""}",
                        style = MaterialTheme.typography.labelSmall,
                        color = SteamTextMuted
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            ReviewBadge(
                text = "${topic.replyCount} 回复",
                color = if (topic.replyCount > 0) SteamPositiveGreen else SteamTextMuted
            )
        }
    }
}

@Composable
private fun ReviewBadge(text: String, color: Color) {
    Surface(
        color = color.copy(alpha = 0.14f),
        shape = RoundedCornerShape(6.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

private fun friendlyLanguage(code: String): String = when (code.lowercase()) {
    "schinese" -> "简体中文"
    "tchinese" -> "繁体中文"
    "english" -> "English"
    "japanese" -> "日语"
    "korean" -> "韩语"
    "russian" -> "俄语"
    "german" -> "德语"
    "french" -> "法语"
    "spanish" -> "西语"
    else -> code
}
