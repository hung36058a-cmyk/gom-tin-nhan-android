package com.inboxbrain.app

import com.inboxbrain.app.data.db.ShopOffer
import com.inboxbrain.app.data.db.SourcedOffer
import com.inboxbrain.app.domain.ShopPriceParser
import com.inboxbrain.app.domain.ShopRanking
import org.junit.Assert.*
import org.junit.Test

class MonthlyShopTest {
    private fun row(id: Long, text: String, shop: Long = id): SourcedOffer {
        val p = ShopPriceParser.parseOffers(text, knownOnly = true).single()
        return SourcedOffer(ShopOffer(id, shop, id, "telegram", "Shop $shop", "", p.productName,
            p.productKey, p.planDuration, p.priceVnd, p.priceDisplay, p.unitQty, p.unitLabel,
            p.unitPriceVnd, p.unitPriceDisplay, p.stockStatus, p.rawLine, id), "live", "msg$id")
    }

    @Test fun monthlyBeforeShortAndAnnualAndOnlyComparePeers() {
        val rows = ShopRanking.groups(listOf(
            row(1, "Claude Pro 1 ngày 2k"), row(2, "Claude Pro 1 năm 600k"),
            row(3, "Claude Pro 30 ngày 125k"), row(4, "Claude Pro 1 tháng 110k"),
            row(5, "Claude Pro 1 tháng 80k hết hàng")
        )).values.single()
        assertEquals(110000L, rows.first().price_vnd)
        assertNull(ShopRanking.lowest(rows))
        val month = rows.filter { ShopRanking.term(it) == ShopRanking.MONTH }
        assertEquals(110000L, ShopRanking.lowest(month))
        assertNull(ShopRanking.lowest(month.take(1)))
    }

    @Test fun quotaIsNotAPriceOrDuration() {
        val a = row(1, "Claude API 10M tokens 5k requests/ngày 1 tháng 180k BH 7 ngày").offer
        assertEquals(180000L, a.price_vnd)
        assertEquals("1 tháng", a.plan_duration)
        assertTrue(a.product_key.contains("5K request/ngày"))
        assertTrue(a.product_key.contains("BH 7 ngày"))
        assertTrue(ShopPriceParser.parseOffers("Claude API 5k requests/ngày").isEmpty())
        val usd = row(3, "Claude API $7/month").offer
        assertEquals(178500L, usd.price_vnd)
        assertEquals(ShopRanking.MONTH, ShopRanking.term(usd))
        val b = row(2, "Claude API 10$/ngày 30 ngày 150k").offer
        assertEquals(ShopRanking.MONTH, ShopRanking.term(b))
        assertTrue(b.product_key.contains("10$ credit/ngày"))
    }

    @Test fun preserveDifferentPlansAndCompareOnlyMatchingQuotas() {
        val rows = listOf(
            row(1, "Claude API Sonnet 1 tháng 10M tokens 130k"),
            row(2, "Claude API Sonnet 30 ngày 10M tokens 120k"),
            row(3, "Claude API Opus 30 ngày 10M tokens 110k", 1),
            row(4, "Claude API Sonnet 1 tháng 20M tokens 150k", 1),
            row(5, "Claude API Sonnet 1 tháng 10M tokens 90k BH full", 1)
        )
        val groups = ShopRanking.groups(rows)
        assertEquals(4, groups.size)
        assertEquals(120000L, ShopRanking.lowest(groups.values.single { it.size == 2 }))
    }
}
