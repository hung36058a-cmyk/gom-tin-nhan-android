package com.inboxbrain.app

import com.inboxbrain.app.data.db.ShopOffer
import com.inboxbrain.app.data.db.SourcedOffer
import com.inboxbrain.app.domain.*
import com.inboxbrain.app.work.DailyTime
import org.junit.Assert.*
import org.junit.Test

class PriceWatchTest {
    private val now = OfficialPrices.checked + 60_000L
    private fun price(id: Long, amount: Long) = ShopOffer(
        id, id, id, ShopLinks.ZALO, "Sample $id", "", "ChatGPT Plus", "chatgpt plus",
        "1 tháng", amount, "$amount đ", stock_status = "", raw_line = "ChatGPT Plus 1 tháng", ts = now)

    @Test fun dailyTaipei() {
        val at = OfficialPrices.checked + 17 * 3_600_000L
        assertEquals(at, DailyTime.next(at - 1))
        assertFalse(DailyTime.due(at - 1, 0L))
        assertTrue(DailyTime.due(at, 0L))
        assertFalse(DailyTime.due(at + 1, at))
        assertEquals(at + OfficialPrices.DAY, DailyTime.next(at))
    }

    @Test fun monthlyOnlyAndRoi() {
        val o = price(1, 255000)
        val quote = OfficialPrices.match(o, now, emptyMap())!!
        assertEquals(100, quote.roi)
        assertEquals(50, quote.saving)
        assertNull(OfficialPrices.match(o.copy(plan_duration = "1 năm"), now, emptyMap()))
        assertNull(OfficialPrices.match(o.copy(raw_line = "dùng chung"), now, emptyMap()))
        assertNull(OfficialPrices.match(o.copy(stock_status = "Hết hàng"), now, emptyMap()))
        assertNull(OfficialPrices.match(o, now + 31 * OfficialPrices.DAY, emptyMap()))
    }

    @Test fun compareAgainstPublisherAndKeepTies() {
        val list = listOf(price(1, 250000), price(2, 220000), price(3, 220000),
            price(4, 100000).copy(ts = now - 9 * OfficialPrices.DAY))
        val best = OfficialPrices.deals(list.map { SourcedOffer(it, "a", "msg") }, now, emptyMap())
        assertEquals(setOf(2L, 3L), best.map { it.offer.id }.toSet())
        assertTrue(best.all { it.original == 510000L })
    }

    @Test fun noCheckout() {
        assertTrue(MenuRules.isShop("Sample Shop", emptyList()))
        assertFalse(MenuRules.isShop("Calendar", listOf("Reminder")))
        assertTrue(MenuRules.allows("📁 Danh mục", "category:12"))
        assertFalse(MenuRules.allows("Mua ngay", "category:12"))
        assertFalse(MenuRules.allows("Bảng giá", "checkout:42"))
        assertFalse(MenuRules.allows("Sản phẩm", "cat:buy:5"))
        assertFalse(MenuRules.allows("ChatGPT", "https://example.org"))
    }

    @Test fun publisherMonthlyOnly() {
        val src = OfficialPrices.sources.getValue("Claude Pro")
        assertEquals(20.0, src.parse("Pro $17 if annual. $20 if billed monthly.")!!, 0.001)
        assertNull(src.parse("Pro $17 if annual."))
        assertNull(src.parse("$20 if billed monthly. $25 if billed monthly."))
    }

    @Test fun zaloSeller() {
        val sale = SaleFilter.classify(ShopLinks.ZALO, "Sample Shop", "ChatGPT Plus 1 tháng 120k")
        assertEquals(120000L, sale!!.offers.single().priceVnd)
        assertNull(SaleFilter.classify(ShopLinks.ZALO, "Sample Shop", "Mình cần mua ChatGPT Plus 120k"))
    }
}
