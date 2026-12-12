package com.inboxbrain.app

import com.inboxbrain.app.data.db.Message
import com.inboxbrain.app.domain.ShopPriceParser
import com.inboxbrain.app.llm.PromptBuilder
import com.inboxbrain.app.llm.TemplateDraftEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class P3AndShopTest {

    @Test
    fun shopPriceParserComparesUnitPriceForSpotifyAndClaudeApi() {
        val msg1 = """
            🔥 RESTOCK (@shopA_bot)
            Spotify Premium 1 tháng: 35k (còn hàng)
            Claude API 5$ credit: 110k (còn hàng)
        """.trimIndent()
        val msg2 = """
            ⚡ Cập nhật t.me/shopB_bot
            Spotify Premium 1 năm: 240k (còn hàng)
            Claude API 10$ credit: 180k (còn hàng)
        """.trimIndent()
        val msg3 = """
            ✅ Mới về @shopC_bot
            Spotify Premium 3 tháng: 75k (còn hàng)
            Claude API 20$ credit: 340k (còn hàng)
            Claude Pro 1 tháng: $6
        """.trimIndent()

        assertTrue(ShopPriceParser.isTelegram("org.telegram.messenger"))
        assertTrue(ShopPriceParser.isTelegram("org.telegram.plus"))
        assertTrue(ShopPriceParser.isTelegram("tw.nekomimi.nekogram"))
        assertTrue(ShopPriceParser.looksLikeShop("org.telegram.messenger", "Kho Acc Bot", msg1))
        assertFalse(ShopPriceParser.looksLikeShop("org.telegram.messenger", "Bạn Hưng", "Tối đi cafe không?"))

        val all = ShopPriceParser.parseOffers(msg1, "Shop A") +
            ShopPriceParser.parseOffers(msg2, "Shop B") +
            ShopPriceParser.parseOffers(msg3, "Shop C")

        // Spotify: 1 nam 240k (20k/thang) < 3 thang 75k (25k/thang) < 1 thang 35k (35k/thang)
        val spotify = all.filter { it.productName == "Spotify" }.sortedBy { it.unitPriceVnd }
        assertEquals(3, spotify.size)
        assertEquals(20_000L, spotify[0].unitPriceVnd)
        assertEquals(25_000L, spotify[1].unitPriceVnd)
        assertEquals(35_000L, spotify[2].unitPriceVnd)
        assertEquals("tháng", spotify[0].unitLabel)

        // Claude API: 20$ 340k (17k/$) < 10$ 180k (18k/$) < 5$ 110k (22k/$)
        val claudeApi = all.filter { it.productName == "Claude API" }.sortedBy { it.unitPriceVnd }
        assertEquals(3, claudeApi.size)
        assertEquals(17_000L, claudeApi[0].unitPriceVnd)
        assertEquals(18_000L, claudeApi[1].unitPriceVnd)
        assertEquals(22_000L, claudeApi[2].unitPriceVnd)
        assertEquals("1$ credit", claudeApi[0].unitLabel)

        // Claude Pro tach rieng khoi Claude API, gia USD $6 -> 153.000d / thang
        val claudePro = all.first { it.productName == "Claude Pro" }
        assertEquals(6 * ShopPriceParser.USD_TO_VND, claudePro.priceVnd)
    }

    @Test
    fun shopPriceParserInheritsProductHeaderAcrossMultiLineBotMessages() {
        val multiLineBot = """
            🎵 SPOTIFY PREMIUM CHÍNH CHỦ
            Gói 1 tháng - 30k (còn hàng)
            Gói 1 năm - 220k (còn hàng)
            🤖 CLAUDE API CREDIT
            10$ credit - 175k
        """.trimIndent()
        val parsed = ShopPriceParser.parseOffers(multiLineBot, "Bot Shop Giá Rẻ")
        val spotify = parsed.filter { it.productName == "Spotify" }.sortedBy { it.unitPriceVnd }
        assertEquals(2, spotify.size)
        assertEquals(18_333L, spotify[0].unitPriceVnd)
        assertEquals(30_000L, spotify[1].unitPriceVnd)

        val claude = parsed.first { it.productName == "Claude API" }
        assertEquals(17_500L, claude.unitPriceVnd)
    }

    @Test
    fun promptBuilderRespectsReplyStyleAndZhBeta() {
        val sample = listOf(
            Message(
                id = 1,
                conv_id = 1,
                sender = "Lan",
                body = "Chiều mai 15h họp nhé?",
                body_search = "chieu mai 15h hop nhe",
                ts = 1000L,
                pkg = "com.zing.zalo",
                nkey = "k",
                hash = "h",
                un = 0L,
            )
        )
        val p0 = PromptBuilder.buildReplyPrompt("Lan", sample, replyStyle = 0, zhBeta = false)
        assertTrue(p0.contains("mình"))
        assertFalse(p0.contains("tiếng Trung"))

        val p1 = PromptBuilder.buildReplyPrompt("Lan", sample, replyStyle = 1, zhBeta = true)
        assertTrue(p1.contains("anh/chị"))
        assertTrue(p1.contains("tiếng Trung"))

        val p2 = PromptBuilder.buildReplyPrompt("Lan", sample, replyStyle = 2, zhBeta = false)
        assertTrue(p2.contains("English"))
    }

    @Test
    fun templateDraftEngineAdaptsToMoneyAndDeadlineAndTone() {
        val moneyMsg = listOf(
            Message(
                id = 1,
                conv_id = 1,
                sender = "Lan",
                body = "Chuyển khoản giúp mình 500k vào STK Techcombank nhé",
                body_search = "chuyen khoan",
                ts = 1000L,
                pkg = "com.zing.zalo",
                nkey = "k",
                hash = "h",
                un = 0L,
            )
        )
        val d0 = TemplateDraftEngine.draftReply(moneyMsg, replyStyle = 0)
        assertTrue(d0.ok)
        assertTrue(d0.text.contains("mình"))
        assertTrue(d0.text.contains("chuyển khoản"))

        val d2 = TemplateDraftEngine.draftReply(moneyMsg, replyStyle = 2)
        assertTrue(d2.text.contains("payment"))
    }
}
