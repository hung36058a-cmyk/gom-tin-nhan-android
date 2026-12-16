package com.inboxbrain.app

import com.inboxbrain.app.collector.Extractor
import com.inboxbrain.app.data.db.ShopOffer
import com.inboxbrain.app.data.db.SourcedOffer
import com.inboxbrain.app.domain.SaleFilter
import com.inboxbrain.app.domain.ShopLinks
import com.inboxbrain.app.domain.ShopRanking
import org.junit.Assert.*
import org.junit.Test

class SaleFilterTest {
    private fun sale(text: String, title: String = "Bạn bè") =
        SaleFilter.classify(ShopLinks.ZALO, title, text)

    @Test fun rejectUnrelatedSourcesEvenWhenTheyMentionPrices() {
        for (pkg in listOf("com.facebook.orca", "com.facebook.mlite", "shop.web", "com.google.android.gm",
            "com.instagram.android", "fake.telegram.reader", "org.telegram.messenger.evil")) {
            assertNull(pkg, SaleFilter.classify(pkg, "Shop", "Bán tai nghe 300k"))
        }
        assertNull(SaleFilter.classify(ShopLinks.TELEGRAM, "Shop", "Bán áo 70k", outgoing = true))
        assertNull(SaleFilter.classify(ShopLinks.ZALO, "Shop", "Hết hàng", collapsed = true))
    }

    @Test fun privateConversationInsideShopIsStillPrivate() {
        for (text in listOf("Bạn gặp mình lúc 6h", "Mình vừa về nhà", "Hẹn mai nhé", "Bạn bán máy không?",
            "Cần mua iPhone 13 giá 5tr", "Cho mình xin giá ChatGPT Plus 100k", "Còn hàng không?",
            "Bạn chuyển khoản giúp mình 350k", "Đã nhận tiền 100k", "Mã xác minh 123456",
            "Đơn hàng đã giao 300k", "Đã mua Claude Pro 150k", "Bạn có 3 tin nhắn mới",
            "Bạn đang làm gì", "Tiền điện: 150k", "Mình chuyển tiền 200k rồi", "Xin giá dịch vụ", "Mình còn hàng đống việc", "Mình mới về nhà",
            "Lớp học có sẵn tài liệu", "Nhà còn hàng xóm", "Nhận làm lớp trưởng", "Minh: 100k")) {
            assertNull(text, sale(text, "Example Shop"))
        }
    }

    @Test fun listingsWithoutPriceAndStockUpdatesRemainVisible() {
        for (text in listOf("Thanh lý bàn học, inbox", "Bán áo khoác size L", "Nhận thiết kế logo",
            "Khuyến mãi cuối tuần", "Giảm 30% giày thể thao", "Nhập hàng mới", "Bàn học hết hàng",
            "Restock Claude Pro", "出售二手桌子，私訊", "For sale: monitor")) {
            val row = requireNotNull(sale(text)) { text }
            assertTrue(text, row.offers.none { it.priceVnd > 0 })
        }
        assertEquals("Hết hàng", sale("Bàn học hết hàng")?.kind)
        assertTrue(sale("出售手機 NT\$5000")!!.offers.isEmpty())
    }

    @Test fun ordinaryGoodsAndExistingSubscriptions() {
        val item = sale("Bán bàn học giá 350k")!!.offers.single()
        assertEquals(350000L, item.priceVnd)
        assertEquals("item:ban hoc", item.productKey)
        assertEquals(item.productKey, sale("Bàn học hết hàng")!!.offers.single().productKey)
        assertEquals(120000L, sale("Áo khoác: 120k")!!.offers.single().priceVnd)
        assertEquals("Áo khoác: 120k", Extractor.splitBody(true, "Shop", "Áo khoác: 120k").body)
        assertEquals(115000L, sale("Claude Pro 1 tháng: 115k")!!.offers.single().priceVnd)
        assertEquals(2, sale("Bán ghế: 150k\nBàn: 200k")!!.offers.size)
        assertEquals("Bảo hành 6 tháng", SaleFilter.quality("Bảo hành 6 tháng"))
    }

    private fun row(id: Long, shop: String, price: Long, ts: Long = id, stock: String = "",
                    term: String = "1 tháng", detail: String = "") = SourcedOffer(
        ShopOffer(id = id, msg_id = id, conv_id = id, pkg = ShopLinks.TELEGRAM, shop_name = shop,
            shop_username = "", product_name = "Claude Pro", product_key = "claude pro",
            plan_duration = term, price_vnd = price, price_display = price.toString(),
            stock_status = stock, raw_line = detail, ts = ts), "live", "notification")

    @Test fun dealsRequireComparableFreshAvailableListings() {
        val cheap = row(2,"A",90000)
        val other = row(1,"B",100000)
        assertNotNull(ShopRanking.bestNewDeal(listOf(cheap, other), 1, 100))
        for (bad in listOf(row(1,"A",100000), row(1,"B",99000), row(1,"B",100000,term="3 tháng"),
            row(1,"B",100000,stock="Hết hàng"), row(1,"B",100000,detail="Bảo hành 2 tháng"))) {
            assertNull(ShopRanking.bestNewDeal(listOf(cheap, bad), 1, 100))
        }
        assertNull(ShopRanking.bestNewDeal(listOf(cheap, other), 1, 87_000_000))
        assertNull(ShopRanking.bestNewDeal(listOf(cheap, other, row(3,"A",0,stock="Hết hàng",term="")), 1, 100))
    }
}
