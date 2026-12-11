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
    fun shopPriceParserParsesMultiLineSaasOffersAndSortsCheapest() {
        val msg1 = """
            🔥 RESTOCK (@shopA_bot)
            ChatGPT Plus 1 tháng: 95k (còn hàng)
            Claude Pro 1 tháng: 165.000đ
        """.trimIndent()
        val msg2 = """
            ⚡ Cập nhật t.me/shopB_bot
            ChatGPT Plus 1m - 79k - còn hàng
            OpenAI API Credit: $5 (in stock)
        """.trimIndent()

        assertTrue(ShopPriceParser.looksLikeShop("org.telegram.messenger", "Kho Acc Bot", msg1))
        assertFalse(ShopPriceParser.looksLikeShop("org.telegram.messenger", "Bạn Hưng", "Tối đi cafe không?"))

        val offers1 = ShopPriceParser.parseOffers(msg1, "Shop A")
        val offers2 = ShopPriceParser.parseOffers(msg2, "Shop B")
        assertEquals(2, offers1.size)
        assertEquals(2, offers2.size)
        assertEquals("shopA_bot", offers1.first().shopUsername)
        assertEquals("shopB_bot", offers2.first().shopUsername)

        val chatGptOffers = (offers1 + offers2).filter { it.productKey.contains("chatgpt") }
            .sortedBy { it.priceVnd }
        assertEquals(2, chatGptOffers.size)
        assertEquals(79_000L, chatGptOffers.first().priceVnd)
        assertEquals(95_000L, chatGptOffers.last().priceVnd)

        val apiOffer = offers2.first { it.productKey.contains("openai") }
        assertEquals(5 * ShopPriceParser.USD_TO_VND, apiOffer.priceVnd)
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
