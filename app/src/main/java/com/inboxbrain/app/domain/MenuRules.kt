package com.inboxbrain.app.domain

import com.inboxbrain.app.core.Folding

/** Both the visible caption and the callback wire value must describe browsing. */
object MenuRules {
    private val shop = Regex("""\b(?:shop|store|cua hang|bang gia|danh muc san pham|product list|kho hang|mua hang|san pham dang ban)\b""")
    private val nav = Regex("""(?:(?:xem|chon|tat ca|view|show|all) )?(?:danh muc(?: san pham| hang hoa| dich vu)?|san pham(?: hien co| dang ban| co san| ai)?|danh sach(?: san pham| hang hoa| goi| dich vu)?|bang gia(?: san pham| dich vu)?|gia|kho hang|cua hang|shop|store|hang hoa|dich vu|goi dich vu|phan loai|loai san pham|categories|products?|catalog(?:ue)?|price list|prices?|product list|view products|next(?: page)?|tiep(?: theo)?|trang tiep(?: theo)?|trang sau|trang \d+|page \d+|xem them|more|ai|tai khoan(?: ai| premium)?|cong cu ai|giai tri|hoc tap|thiet ke|van phong|phan mem|mang xa hoi|tai khoan giai tri|streaming|vpn|ai tools|tools|other|khac)""")
    private val back = Regex("""(?:quay lai(?: danh muc| menu| trang chu)?|tro lai|tro ve(?: menu)?|ve menu|back(?: to (?:menu|categories))?|home|main menu|menu(?: chinh)?|trang chu)""")
    private val product = Regex("""(?:(?:xem|chi tiet|goi|tai khoan|nhom|dich vu) )?(?:chat ?gpt|gpt|openai|claude|gemini|google ai|canva|capcut|spotify|netflix|youtube|cursor|perplexity|grok|github|copilot|midjourney|suno|kling|veo|notion|telegram|duolingo|zoom|adobe|figma|office|microsoft|turnitin|elevenlabs|runway|windsurf|grammarly|deepseek|openrouter|api)(?: (?:pro|plus|max|go|ultra|ai|api|premium|team|business|family|ca nhan|dung rieng|dung chung|tai khoan|chinh chu|[0-9]{1,3}x?|x[0-9]{1,2}|thang|months?|ngay|days?|nam|years?|365|copilot|credit|shop)){0,7}""")
    private val code = Regex("""(?:(?:view|show|get|open|select|list)[_:.|-])?(?:main_menu|menu|home|back|catalog(?:ue)?|categories|category|cats?|cate|categ|list|products?|prod|item[s]?|details?|services?|price_list|prices?|bang_gia|danh_muc|san_pham|dich_vu|page|next|shop|store|group|subcat|subcategory|plans?|packages?|nhom|dm|sp)(?:[_:./|-](?:\d{1,16}|[0-9a-f]{8,32}|ai|chatgpt|claude|gemini|canva|capcut|spotify|netflix|youtube|openai|cursor|page|list|all|next|category|cat|cate|products?|items?|shop|home|back|main|menu|prices?|detail|group|show|view|services?|plans?)){0,6}""")
    private val unsafe = Regex("""(?:buy|order|checkout|pay|confirm|purchase|cart|deposit|topup|charge|wallet|balance|delete|transfer|subscribe|activate|renew|withdraw|mua|chot|thanhtoan|dathang|naptien|xacnhan|giahan|dangky|giohang|huydon|nhapma|password|token|login|otp)""")
    private val price = Regex("""(?:[$₫€£]|\d\s*(?:k\b|vnd|usd|đ|dong\b))""", RegexOption.IGNORE_CASE)
    fun caption(label: String): String = Folding.fold(label)
        .replace(Regex("""^[^\p{L}\d]+|[^\p{L}\d]+$"""), "")
        .replace(Regex("""^\d{1,2}\s*[.)\-:|]\s*"""), "")
        .replace(Regex("""\s*[\[(]\s*\d+\s*(?:san pham|sp|items?|products?)?\s*[\])]?$"""), "")
        .replace(Regex("""\s+"""), " ").trim()

    fun isBack(label: String) = back.matches(caption(label))
    fun allowsReply(label: String): Boolean {
        if (label.length !in 1..80 || label.any { it.isISOControl() } ||
            label.any { it in "/@#=?" } || price.containsMatchIn(label)) return false
        val c = caption(label)
        return nav.matches(c) || product.matches(c) || back.matches(c)
    }

    fun isShop(title: String, recent: List<String>): Boolean =
        shop.containsMatchIn(Folding.fold(title)) || recent.any {
            shop.containsMatchIn(Folding.fold(it)) ||
                (ShopPriceParser.hasProduct(it) && ShopPriceParser.parseOffers(it, knownOnly = true).isNotEmpty())
        }
    fun allows(label: String, data: String): Boolean {
        if (!allowsReply(label) || data.length !in 1..64) return false
        val raw = data.lowercase()
        if (unsafe.containsMatchIn(raw.filter { it.isLetter() })) return false
        return code.matches(raw) || (product.matches(caption(label)) && product.matches(raw.replace('_', ' ')))
    }
}
