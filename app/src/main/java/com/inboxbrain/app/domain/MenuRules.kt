package com.inboxbrain.app.domain

import com.inboxbrain.app.core.Folding

/** Both the visible caption and the callback wire value must describe browsing. */
object MenuRules {
    private val shop = Regex("""\b(?:shop|store|cua hang|bang gia|danh muc san pham|product list|kho hang|mua hang|san pham dang ban)\b""")
    private val nav = Regex("""(?:xem )?(?:danh muc(?: san pham)?|san pham|tat ca san pham|bang gia|gia|danh sach san pham|kho hang|categories|products?|catalog|price list|prices|next|tiep|trang tiep|trang sau|trang \d+|quay lai|back|menu|menu chinh|ai|tai khoan ai|chatgpt|claude|gemini|canva|capcut|spotify|netflix|youtube|openai|cursor)""")
    private val payload = Regex("""(?:view[_:-])?(?:menu|main_menu|back|home|catalog|categories|category|cat|list|products|show_products|price_list|prices|bang_gia|danh_muc|san_pham|page|next)(?:[_:.-](?:\d{1,10}|ai|chatgpt|claude|gemini|canva|capcut|spotify|netflix|youtube|openai|cursor|page|list|all|next)){0,4}""")
    fun isShop(title: String, recent: List<String>): Boolean =
        shop.containsMatchIn(Folding.fold(title)) || recent.any {
            shop.containsMatchIn(Folding.fold(it)) ||
                (ShopPriceParser.hasProduct(it) && ShopPriceParser.parseOffers(it, knownOnly = true).isNotEmpty())
        }
    fun allows(label: String, data: String): Boolean {
        val caption = Folding.fold(label).trim().replace(Regex("""^[^\p{L}\d]+|[^\p{L}\d]+$"""), "").trim()
        return nav.matches(caption) && payload.matches(data.lowercase())
    }
}
