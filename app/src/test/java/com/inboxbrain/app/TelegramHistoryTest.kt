package com.inboxbrain.app

import com.inboxbrain.app.collector.Extractor
import com.inboxbrain.app.collector.MessageFilter
import com.inboxbrain.app.data.db.ShopOffer
import com.inboxbrain.app.data.db.SourcedOffer
import com.inboxbrain.app.domain.ShopPriceParser
import com.inboxbrain.app.domain.ShopRanking
import com.inboxbrain.app.domain.TelegramHistory
import com.inboxbrain.app.domain.TelegramShopLink
import org.junit.Assert.*
import org.junit.Test
import com.inboxbrain.app.domain.ShopLinks
import com.inboxbrain.app.domain.WebPrices
import org.jsoup.Jsoup

class TelegramHistoryTest {
    @Test fun localGroupSheetPreservesDateAndSource() {
        val sheet = """{"type":"zalo_group","id":"demo","name":"Example Store","shop_url":"https://zalo.me/g/sample","messages":[{"id":1,"date_unixtime":"1700000000","type":"message","text":"CapCut Pro: 49k - Canva Pro: 17k"}]}"""
        val shop = TelegramHistory.scan(sheet.reader()).shops.single()
        assertEquals(ShopLinks.ZALO, shop.pkg)
        assertEquals("https://zalo.me/g/sample", shop.destination)
        assertEquals(listOf(49000L,17000L), shop.quotes.map { it.offer.priceVnd })
        assertEquals(1700000000000L, shop.quotes.first().time)
        assertEquals("Hết hàng", ShopPriceParser.parseOffers("Veo3 Pro 350k/1 năm (HẾT HÀNG)").single().stockStatus)
    }

    @Test fun zaloAndShopDestinations() {
        assertTrue(ShopPriceParser.isShopSource("com.zing.zalo"))
        assertFalse(ShopPriceParser.isShopSource("com.example.other"))
        val shop = TelegramHistory.pasted("Example", "Claude Pro: 150k", 1, "zalo.me/g/example")!!
        assertEquals(ShopLinks.ZALO, shop.pkg)
        assertEquals("https://zalo.me/g/example", shop.destination)
        assertEquals(150000L, shop.quotes.single().offer.priceVnd)
        assertNull(ShopLinks.https("https://zalo.me/"))
        assertNull(ShopLinks.https("https://example.com@fake.example/a"))
        assertNull(ShopLinks.https("javascript:alert(1)"))
    }

    @Test fun specificSaleLinkOnly() {
        val line = "Claude Pro 1 tháng 150k"
        val url = "https://example.com/claude/999k"
        assertEquals(url, ShopPriceParser.parseOffers("$line $url").single().saleUrl)
        assertNull(ShopPriceParser.parseOffers("$line\nHỗ trợ: $url").single().saleUrl)
        assertEquals(150000L, ShopPriceParser.parseVndPrice("9k credits 150k")?.first)
    }

    @Test fun publicPageSkipsAmbiguousPrices() {
        val base = "https://example.com/list"
        val doc = Jsoup.parse("""<article><a href="/pro">Claude Pro 1 tháng</a> <del>230k</del> 150k</article>
            <article>ChatGPT Plus 100k 200k</article>""", base)
        val offer = WebPrices.parse(doc, base, 1)!!.quotes.single().offer
        assertEquals("https://example.com/pro", offer.saleUrl)
        assertEquals(150000L, offer.priceVnd)
    }

    @Test
    fun targetsOnlySpecificTelegramChats() {
        assertEquals("tg://resolve?domain=sample_bot", TelegramShopLink.uri("https://t.me/sample_bot"))
        assertEquals("tg://resolve?domain=sample_bot", TelegramShopLink.uri("@sample_bot"))
        assertEquals("tg://openmessage?user_id=5332211000",
            TelegramShopLink.uri(TelegramShopLink.fromExport("bot_chat:5332211000")!!))
        assertNull(TelegramShopLink.fromExport("paste:Shop"))
        assertNull(TelegramShopLink.uri("https://t.me/example_bot?start=command"))
        assertNull(TelegramShopLink.uri("user_id:0"))
        assertNull(TelegramShopLink.uri(""))
    }

    @Test
    fun distinguishesAdminAndSlotAndHonorsZeroOnBotSelections() {
        fun parse(body: String) = ShopPriceParser.parseOffers(body, knownOnly = true).single()
        val admin = parse("[ADMIN] ChatGPT TEAM 1M\nGiá: 150.000đ\nKho hiện tại: 0 tài khoản")
        val slot = parse("Bạn đã chọn [SLOT] ChatGPT TEAM 1M - 80.000đ\nSố lượng còn lại: còn 4\nMô tả: gọi admin")
        assertNotEquals(admin.productKey, slot.productKey)
        assertEquals("Hết hàng", admin.stockStatus)
        assertEquals("Còn hàng", slot.stockStatus)
        val quotaAlert = parse("[LINK] Gemini Plus 200GB 6 tháng\nGiá: 35.000đ\nTồn kho: 10")
        val quotaEmpty = parse("Bạn đã chọn [LINK] Gemini Plus 200GB 6 tháng - 35.000đ\nSố lượng còn lại: còn 0")
        assertEquals(quotaAlert.productKey, quotaEmpty.productKey)
        assertEquals(quotaAlert.planDuration, quotaEmpty.planDuration)
        assertEquals("Hết hàng", quotaEmpty.stockStatus)
        val depleted = parse("[SLOT] ChatGPT TEAM 1M\nSố lượng còn lại: còn 0")
        assertEquals(slot.productKey, depleted.productKey)
        assertEquals(slot.planDuration, depleted.planDuration)
        assertEquals("Hết hàng", depleted.stockStatus)
        assertEquals("Không báo giá", depleted.priceDisplay)
        assertEquals("Hết hàng", parse("Claude Pro 1 tháng 90k · còn 0").stockStatus)
        assertEquals("Hết hàng", parse("ChatGPT Plus 1M 90k · hết số lượng").stockStatus)
    }

    @Test
    fun zeroStockWithoutPriceSupersedesPriorQuoteInExport() {
        val json = """{"name":"Sample","type":"bot_chat","id":45,"messages":[
            {"id":1,"type":"message","date_unixtime":100,"text":"Claude Pro 1 tháng 150k"},
            {"id":2,"type":"message","date_unixtime":110,"text":"Claude Pro 1 tháng\nTồn kho: 0"}]}"""
        val current = TelegramHistory.scan(json.reader()).shops.single().quotes.single()
        assertEquals(110000L, current.time)
        assertEquals("Hết hàng", current.offer.stockStatus)
    }

    @Test
    fun liveTelegramQuotesKeepTheirSourceAndDoNotCountReceipts() {
        val flat = ShopPriceParser.parseOffers("Zoom Pro 3 tháng Thêm: 2 Tồn kho: 8 Giá: 360.000đ", knownOnly = true).single()
        assertEquals(120_000L, flat.unitPriceVnd)
        val alert = ShopPriceParser.parseOffers("Hàng mới\nGrammarly 1 tháng\nGiá: 61.000đ", knownOnly = true).single()
        assertEquals("", alert.stockStatus)
        assertEquals("Grammarly", alert.productName)
        assertTrue(ShopPriceParser.parseOffers("Đơn hàng hoàn tất\nCanva Pro 60k", knownOnly = true).isEmpty())
        val m = com.inboxbrain.app.collector.Extracted("org.telegram.messenger", "Sample", "Sample", "Stock", 10, false, false)
        val label = "Suno Pro 1 Month - 2.5 USDT (Kho: 5)"
        val out = Extractor.attachPriceActions(listOf(m, m), listOf("Reply", label, label))
        assertEquals(m, out.first())
        assertEquals("Stock\n$label", out.last().body)
        assertEquals(63_750L, ShopPriceParser.parseOffers(out.last().body, knownOnly = true).single().priceVnd)
        val other = m.copy(pkg = "other")
        assertEquals(other, Extractor.attachPriceActions(listOf(other), listOf(label)).single())
    }

    @Test
    fun readsStockOnButtonsAndDualCurrencyChannel() {
        val dual = ShopPriceParser.parseOffers("Canva Pro 1 tháng\nGiá: 89.000đ • $3.50\nTổng còn: 0").single()
        assertEquals(89_000L, dual.priceVnd)
        assertEquals("Hết hàng", dual.stockStatus)
        val button = ShopPriceParser.parseOffers("Suno Pro 2 Months - 4.2 USDT (Kho: 9)").single()
        assertEquals(53_550L, button.unitPriceVnd)
        assertEquals("Còn hàng", button.stockStatus)
    }

    @Test
    fun stockAlertsKeepTheirPlanAndIgnoreNonPriceAmounts() {
        fun parse(title: String, count: Int) = ShopPriceParser.parseOffers(
            "$title\n📦 Tồn kho: $count\n💰 Giá bán: 132.000đ • $5.20", knownOnly = true
        ).single()
        val quote = parse("Runway Pro 9k credits 60D BH 12 ngày", 0)
        assertEquals("Runway PRO · 9kcredits", quote.productName)
        assertEquals("60 ngày", quote.planDuration)
        assertEquals("Hết hàng", quote.stockStatus)
        assertEquals(66_000L, quote.unitPriceVnd)
        assertTrue(quote.rawLine.contains("Runway"))
        val team = parse("CapCut Team 1th", 9)
        assertEquals("CapCut Team", team.productName)
        assertEquals("Còn hàng", team.stockStatus)
        assertEquals("1 tháng", team.planDuration)
        assertEquals("", parse("Wink VIP+ BH 5D", 1).planDuration)
        assertEquals("gói 6–8 days", parse("Canva Pro 6–8 days", 4).unitLabel)
        assertEquals(3_960_000L, parse("Claude Pro 1D", 1).unitPriceVnd)
    }

    @Test
    fun fullExportScansRichTextAndButtonsWithoutStoringServiceOrOwnMessages() {
        val json = """
        {"personal_information":{"user_id":10},"chats":{"list":[
          {"type":"bot_chat","id":5332211000,"name":"A","messages":[
            {"id":3,"type":"message","date_unixtime":"300","from_id":"user10","text":"Claude Pro 1 tháng 5k"},
            {"id":2,"type":"message","date_unixtime":"200","from_id":"user5332211000",
             "text":[{"type":"bold","text":"Claude Pro"}," 1 tháng: ",{"type":"strikethrough","text":"150k"}," 120k"],
             "text_entities":[{"text":"ChatGPT Plus 500k"}]},
            {"id":1,"type":"message","date_unixtime":"100","text":"Claude Pro 1 tháng 90k"},
            {"id":4,"type":"service","date_unixtime":"400","text":"Claude Pro 1 tháng 1k"}]},
          {"type":"private_channel","id":2,"name":"B","messages":[
            {"id":1,"type":"message","date_unixtime":305,"text":"Bảng giá",
             "inline_bot_buttons":[[{"text":"Claude Pro 3 tháng 300.000₫","data":"ignore"}]]}]},
          {"type":"personal_chat","id":3,"name":"C","messages":[
            {"id":1,"type":"message","date_unixtime":305,"text":"Chuyển khoản 500k nhé"}]}
        ]}}
        """.trimIndent()
        val scan = TelegramHistory.scan(json.reader())
        assertEquals(3, scan.chats)
        assertEquals(6, scan.messages)
        assertEquals(2, scan.shops.size)
        val a = scan.shops.first { it.title == "A" }
        assertEquals("bot_chat:5332211000", a.key)
        assertEquals(120_000L, a.quotes.single().offer.unitPriceVnd)
        assertEquals(200_000L, a.quotes.single().time)
        assertEquals(100_000L, scan.shops.first { it.title == "B" }.quotes.single().offer.unitPriceVnd)
    }

    @Test
    fun scansSingleChatBeyondOldLimitsAndRespectsEdits() {
        val rows = (1..520).joinToString(",") {
            """{"id":$it,"type":"message","date_unixtime":$it,"text":"ChatGPT Plus 1 tháng 99k"}"""
        }
        val json = """{"name":"Bot","id":4,"messages":[$rows,
            {"id":521,"type":"message","date_unixtime":1,"edited_unixtime":600,
             "text":"ChatGPT Plus 1 tháng 150k (hết hàng)\nChatGPT Pro 6$/month"}]}"""
        val offers = TelegramHistory.scan(json.reader()).shops.single().quotes.map { it.offer }
        assertEquals(2, offers.size)
        assertEquals("Hết hàng", offers.first { it.productName == "ChatGPT Plus" }.stockStatus)
        assertEquals(153_000L, offers.first { it.productName == "ChatGPT Pro" }.unitPriceVnd)
        for (bad in listOf("{}", "<html>", json.dropLast(1))) {
            assertTrue(runCatching { TelegramHistory.scan(bad.reader()) }.isFailure)
        }
    }

    @Test
    fun keepsProductLabelsAndDistinguishesPlans() {
        val row = "Claude Pro: 150k/tháng"
        assertEquals(row, Extractor.splitBody(true, "Shop A", row).body)
        assertEquals("Shop A", Extractor.splitBody(true, "Telegram", "Shop A: $row").sender)
        val offers = ShopPriceParser.parseOffers("$row | Claude Max 5x 1 tháng 900k\nClaude API 10$ credit: 180k")
        assertEquals(listOf("Claude Pro", "Claude Max 5x", "Claude API"), offers.map { it.productName })
        assertEquals(18_000L, offers.last().unitPriceVnd)
        assertTrue(ShopPriceParser.parseOffers("Claude API 10$ credit").isEmpty())
        assertEquals(25, ShopPriceParser.parseOffers((1..25).joinToString("\n") { "Spotify $it tháng 80k" }).size)
    }

    @Test
    fun rejectsPlaybackEvenWhenPausedAndAllowsRealTelegramMessages() {
        fun accept(pkg: String = "org.telegram.messenger", category: String? = null, style: String? = null,
                   media: Boolean = false, messages: Boolean = false) =
            MessageFilter.accept(pkg, category, style, null, media, messages, false)
        assertFalse(accept(category = "transport"))
        assertFalse(accept(media = true, messages = true))
        assertFalse(accept(style = "DecoratedMediaCustomViewStyle"))
        assertFalse(accept(style = "MediaStyle"))
        assertFalse(accept(pkg = "com.spotify.music"))
        assertFalse(accept(pkg = "com.maxrave.simpmusic", category = "msg", messages = true))
        assertFalse(accept(category = "progress"))
        assertFalse(accept(pkg = "com.generic.unknown"))
        assertTrue(accept())
        assertFalse(accept(pkg = "com.other", category = "msg"))
        assertFalse(accept(pkg = "com.google.android.apps.messaging", messages = true))
    }

    @Test
    fun ranksOnlyLatestComparableOffersAndSeparatesDemoAndOutOfStock() {
        fun item(id: Long, shop: String, unit: String, price: Long, stock: String = "", key: String = "normal") =
            SourcedOffer(ShopOffer(
                id = id, conv_id = id, msg_id = id, pkg = "org.telegram.messenger",
                shop_name = shop, shop_username = "", product_name = "Claude Pro", product_key = "claude pro",
                plan_duration = "1 tháng", price_vnd = price, price_display = "$price",
                unit_label = unit, unit_price_vnd = price, stock_status = stock, raw_line = "", ts = id,
            ), if (id == 1L) "export:1" else "live", key)
        val groups = ShopRanking.groups(listOf(
            item(1, "A", "tháng", 50_000), item(2, "A", "tháng", 150_000),
            item(3, "B", "tháng", 100_000), item(4, "C", "gói", 20_000),
            item(5, "D", "tháng", 10_000, "Hết hàng"), item(6, "E", "tháng", 5_000, key = "demo_1")
        ))
        assertTrue(ShopRanking.groups(listOf(item(1, "Demo", "gói", 20_000, key = "demo_1"))).isEmpty())
        assertTrue(ShopRanking.stockLabel(item(2, "Store", "gói", 20_000, "Còn hàng").offer).contains("chưa rõ"))
        val edu = item(8, "School", "tháng", 20_000)
        val separated = ShopRanking.groups(listOf(edu.copy(offer = edu.offer.copy(raw_line = "Claude Pro K12")),
            item(7, "B", "tháng", 100_000), item(6, "C", "tháng", 10_000)), since = 7)
        assertEquals(2, separated.size)
        assertEquals("B", separated.getValue("claude pro|tháng").single().shop_name)
        assertTrue(ShopRanking.groups(listOf(edu, item(10, "D", "tháng", 10_000, key = "demo_1")), since = 9).isEmpty())
        assertEquals(2, groups.size)
        assertEquals(listOf("B", "A", "D"), groups.getValue("claude pro|tháng").map { it.shop_name })
    }
}
