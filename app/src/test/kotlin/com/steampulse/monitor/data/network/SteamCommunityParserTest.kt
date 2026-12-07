package com.steampulse.monitor.data.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SteamCommunityParserTest {

    @Test
    fun parseDiscussionsHtml_extractsTopicsRepliesAndTimestamps() {
        val html = """
            <html><body>
              <div class="forum_topics_container">
                <div class="forum_topic">
                  <a class="forum_topic_overlay" href="https://steamcommunity.com/app/480/discussions/0/100000000000000001/"></a>
                  <div class="forum_topic_reply_count">4</div>
                  <div class="forum_topic_lastpost" data-timestamp="1794405585">11 Nov</div>
                  <div class="forum_topic_name">建议优化跑步动画</div>
                  <div class="forum_topic_op">PlayerA</div>
                </div>
                <div class="forum_topic">
                  <a class="forum_topic_overlay" href="/app/480/discussions/0/100000000000000002/"></a>
                  <div class="forum_topic_reply_count">0</div>
                  <div class="forum_topic_lastpost" data-timestamp="1794500000">12 Nov</div>
                  <div class="forum_topic_name">Bug feedback</div>
                  <div class="forum_topic_op">PlayerB</div>
                </div>
              </div>
            </body></html>
        """.trimIndent()

        val topics = SteamCommunityParser.parseDiscussionsHtml(html, 480L)
        assertEquals(2, topics.size)
        // Sorted by lastPostTimestamp descending
        assertEquals("100000000000000002", topics[0].topicId)
        assertEquals("Bug feedback", topics[0].title)
        assertEquals("PlayerB", topics[0].author)
        assertEquals(0, topics[0].replyCount)
        assertEquals("https://steamcommunity.com/app/480/discussions/0/100000000000000002/", topics[0].url)

        assertEquals("100000000000000001", topics[1].topicId)
        assertEquals(4, topics[1].replyCount)
        assertEquals(1794405585L, topics[1].lastPostTimestamp)
    }

    @Test
    fun extractDiscountEndTimestamp_parsesBothHtmlEncodedAndRawJson() {
        assertEquals(
            1796666402L,
            SteamCommunityParser.extractDiscountEndTimestamp("discount_end_date&quot;:1796666402")
        )
        assertEquals(
            1796666402L,
            SteamCommunityParser.extractDiscountEndTimestamp("{\"discount_end_date\": 1796666402}")
        )
        assertNull(SteamCommunityParser.extractDiscountEndTimestamp("<html>no discount</html>"))
    }
}
