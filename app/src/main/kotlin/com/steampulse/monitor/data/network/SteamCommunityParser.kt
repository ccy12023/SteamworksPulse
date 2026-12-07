package com.steampulse.monitor.data.network

import com.steampulse.monitor.data.model.DiscussionTopic
import org.jsoup.Jsoup

object SteamCommunityParser {

    fun parseDiscussionsHtml(html: String, appId: Long): List<DiscussionTopic> {
        if (html.isBlank()) return emptyList()
        val doc = Jsoup.parse(html)
        val seen = linkedMapOf<String, DiscussionTopic>()

        val topicElements = doc.select(".forum_topic")
        for (el in topicElements) {
            val linkEl = el.selectFirst("a.forum_topic_overlay[href]") ?: el.selectFirst("a[href*=/discussions/]")
            val href = linkEl?.attr("href")?.trim().orEmpty()
            val topicId = extractTopicId(href) ?: continue

            val title = el.selectFirst(".forum_topic_name")?.text()?.trim()
                ?.ifBlank { linkEl?.text()?.trim().orEmpty() }
                .orEmpty()
            if (title.isBlank()) continue

            val author = el.selectFirst(".forum_topic_op")?.text()?.trim().orEmpty().ifBlank { "Steam 玩家" }
            val replyText = el.selectFirst(".forum_topic_reply_count")?.text()?.replace(",", "")?.trim().orEmpty()
            val replyCount = Regex("""\d+""").find(replyText)?.value?.toIntOrNull() ?: 0
            val ts = el.selectFirst(".forum_topic_lastpost")?.attr("data-timestamp")?.toLongOrNull() ?: 0L

            val fullUrl = if (href.startsWith("http")) {
                href
            } else {
                "https://steamcommunity.com/app/$appId/discussions/0/$topicId/"
            }

            if (!seen.containsKey(topicId)) {
                seen[topicId] = DiscussionTopic(
                    topicId = topicId,
                    title = title,
                    author = author,
                    replyCount = replyCount,
                    lastPostTimestamp = ts,
                    url = fullUrl
                )
            }
        }

        return seen.values
            .sortedByDescending { it.lastPostTimestamp }
            .take(20)
    }

    private fun extractTopicId(href: String): String? {
        val match = Regex("""/discussions/\d+/(\d+)""").find(href)
        return match?.groupValues?.getOrNull(1)
    }

    fun extractDiscountEndTimestamp(storeHtml: String): Long? {
        if (storeHtml.isBlank()) return null
        val match = Regex("""(?:discount_end_date&quot;|"discount_end_date")\s*:\s*(\d+)""")
            .find(storeHtml)
        return match?.groupValues?.getOrNull(1)?.toLongOrNull()
    }
}
