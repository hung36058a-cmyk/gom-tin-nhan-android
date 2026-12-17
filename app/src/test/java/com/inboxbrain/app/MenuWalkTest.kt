package com.inboxbrain.app

import com.inboxbrain.app.domain.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class MenuWalkTest {
    private fun key(label: String, code: String? = null) = MenuKey(12, label, code)
    private fun page(vararg k: MenuKey) = MenuWalk.Page(k.toList())
    private val back = key("⬅ Quay lại", "back")
    private val ai = key("🤖 Tài khoản AI (15)", "category:17")
    private val music = key("Giải trí", "category:19")

    @Test fun branchesEditedInPlace() = runBlocking {
        val root = page(ai, music, key("Mua ngay", "buy:17"))
        val first = page(key("ChatGPT Plus", "view_product:31"), key("Claude Pro", "view_product:33"), back)
        val log = mutableListOf<String>()
        val walk = MenuWalk(0)
        walk.run(root) { k, _ ->
            log.add(k.payload!!)
            when (k.payload) {
                ai.payload -> first
                music.payload -> page(back)
                "back" -> if (log.size < 6) first else root
                else -> page(key("Thanh toán", "confirm"), back)
            }
        }
        assertEquals(listOf("category:17", "view_product:31", "back", "view_product:33", "back",
            "back", "category:19", "back"), log)
        assertEquals(4, walk.opened)
    }

    @Test fun replyKeysAndSiblingAfterNoReply() = runBlocking {
        val log = mutableListOf<String>()
        val walk = MenuWalk(0)
        walk.run(page(key("Danh mục sản phẩm"))) { k, context ->
            log.add(k.label)
            when (k.label) {
                "Danh mục sản phẩm" -> page(key("Claude Pro"), key("ChatGPT Plus"), key("Nạp tiền"))
                "Claude Pro" -> null
                else -> {
                    assertEquals("ChatGPT Plus", context)
                    val text = MenuQuotes.extract("1 tháng 130k\nSố dư: 5k", context)!!
                    val sale = SaleFilter.classify(ShopLinks.TELEGRAM, "Test Shop", text)!!
                    assertEquals(130000L, sale.offers.single().priceVnd)
                    page()
                }
            }
        }
        assertEquals(listOf("Danh mục sản phẩm", "Claude Pro", "ChatGPT Plus"), log)
        assertEquals(2, walk.opened)
        assertEquals(1, walk.missing)
    }

    @Test fun nestedPriceButtonsAndGuard() {
        assertTrue(ai.safe)
        assertTrue(key("Claude Pro 1 tháng", "product_detail_51").safe)
        assertTrue(key("Trang tiếp", "page:3").safe)
        assertFalse(key("ChatGPT Plus 150k", "products:3").safe)
        assertFalse(key("ChatGPT Plus", "purchase:3").safe)
        assertFalse(key("Xác nhận", "cat:3").safe)
        assertFalse(key("Gửi số điện thoại").safe)
        assertFalse(key("ChatGPT\n/mua").safe)
        assertFalse(key("ChatGPT Plus", "cat:buy:5").safe)
        assertNull(MenuQuotes.extract("Số dư: 120k\nNạp tiền", "ChatGPT Plus"))
        val text = MenuQuotes.extract("Bạn muốn chọn gì?\nChatGPT Plus 1 tháng 150k\nClaude Pro 1 tháng 220k\nQuay lại", "")!!
        val offers = SaleFilter.classify(ShopLinks.TELEGRAM, "Test Shop", text)!!.offers
        assertEquals(setOf(150000L, 220000L), offers.map { it.priceVnd }.toSet())
    }

    @Test fun sameNextCallbackOnDifferentPages() = runBlocking {
        val next = key("Trang tiếp", "next")
        val walk = MenuWalk(0)
        var calls = 0
        walk.run(MenuWalk.Page(listOf(next, back), "A")) { _, _ ->
            calls++
            MenuWalk.Page(listOf(next, back), if (calls == 1) "B" else "C")
        }
        assertEquals(3, calls)
        assertFalse(walk.limited)
    }

    @Test fun noLoopAndRotation() = runBlocking {
        val root = page(ai, music)
        val walk = MenuWalk(1, 1)
        walk.run(root) { k, _ -> assertEquals(music, k); root }
        assertTrue(walk.limited)
        assertEquals(1, walk.opened)
    }
}
