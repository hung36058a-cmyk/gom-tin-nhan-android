package com.inboxbrain.app

import com.inboxbrain.app.domain.*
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

    private fun line(id: Long, body: String, conv: Long = 1L, outgoing: Boolean = false) =
        BriefLine(id, conv, "Nhóm", "app", "Lan", body, id, outgoing)

    @Test fun notesArePersonalAndKeepPinnedMessages() {
        val lines = listOf(line(1, "@An ơi"), line(2, "@Anh"), line(3, "Lan đã ghim một tin nhắn"),
            line(4, "@an", outgoing = true), line(5, "小王提及了你", 2), line(6, "@abc @team"),
            line(7, "đã bỏ ghim tin nhắn"), line(8, "hi @test.name", 3))
        val brief = BriefBuilder.build(lines, "@An, test.name") { "team" }
        assertEquals(listOf(8L, 6L, 5L, 3L, 1L), brief.notes.map { it.line.id })
        assertEquals(3, brief.topics.size)
        assertEquals(8, brief.count)
    }

    @Test fun aliasesDoNotLeakAcrossPlatforms() {
        val rows = listOf(line(1, "@an"), line(2, "@an").copy(pkg = "other"),
            line(3, "@binh").copy(pkg = "other"))
        val brief = BriefBuilder.build(rows, "") { if (it == "app") "An" else "@Binh" }
        assertEquals(listOf(3L, 1L), brief.notes.map { it.line.id })
    }

    @Test fun mikaIncludesHistoryBeyondThreadLimitAndMasksCodes() {
        val lines = (1L..550L).map { line(it, "number-$it!") } + line(551, "OTP 999999")
        val parts = BriefBuilder.parts(lines, emptyList(), 512)
        assertTrue(parts.all { it.length <= 512 })
        val body = parts.joinToString("")
        assertTrue((1L..550L).all { body.contains("number-$it!") })
        assertFalse(body.contains("999999"))
    }
}
