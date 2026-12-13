package com.inboxbrain.app.domain

import com.inboxbrain.app.core.Folding
import kotlin.math.roundToLong

data class ParsedShopOffer(
    val productName: String,
    val productKey: String,
    val planDuration: String,
    val priceVnd: Long,
    val priceDisplay: String,
    val unitQty: Double,
    val unitLabel: String,
    val unitPriceVnd: Long,
    val unitPriceDisplay: String,
    val stockStatus: String,
    val shopUsername: String?,
    val rawLine: String,
    val saleUrl: String? = null,
)

// Bo boc san pham & gia theo TUNG DON VI cho cac shop/bot Telegram ban acc, API, goi SaaS gia re.
// Chay thuan Kotlin, khong can ket noi API rieng cua tung shop.
object ShopPriceParser {
    const val USD_TO_VND = 25_500L

    // Danh muc de xuat san trong tab Shop (hien thi ngay de bam/tim kiem; muc nao da co bao gia tu nhay len dau)
    val SUGGESTED_CATEGORIES: List<Pair<String, String>> = listOf(
        "Spotify" to "🎵",
        "Claude API" to "🤖",
        "ChatGPT Plus" to "💬",
        "Claude Pro" to "✨",
        "Cursor Pro" to "💻",
        "OpenAI API" to "🔑",
        "Canva Pro" to "🎨",
        "YouTube Premium" to "▶️",
        "Netflix" to "🎬",
        "CapCut Pro" to "✂️",
        "Gemini" to "💎",
        "GitHub Copilot" to "🐙",
        "Perplexity Pro" to "🔎",
        "OpenRouter API" to "🌐",
        "VPN" to "🛡️",
    )

    fun iconForCategory(name: String): String =
        SUGGESTED_CATEGORIES.firstOrNull { it.first.equals(name, ignoreCase = true) }?.second ?: "📦"

    private val shopTitleCueRe = Regex(
        "\\b(?:bot|shop|store|acc|account|saas|premium|api|key|kho|gia re|digital|license|market)\\b",
        RegexOption.IGNORE_CASE,
    )

    private val shopBodyCueRe = Regex(
        "\\b(?:restock|con hang|in stock|het hang|out of stock|bao hanh|warranty|slot|acc|account|" +
            "chinh chu|cap san|nang cap|upgrade|api|credit|key|mua ngay|order|bot|t\\.me/|/start|" +
            "chatgpt|claude|cursor|canva|capcut|netflix|spotify|youtube|gemini|copilot|perplexity|" +
            "midjourney|grok|notion|adobe|figma|office|microsoft 365|windsurf|elevenlabs|runway|kling|veo|openrouter)\\b",
        RegexOption.IGNORE_CASE,
    )

    private val usernameRe = Regex(
        "(?:https?://)?t\\.me/([a-zA-Z0-9_]{4,32})|@([a-zA-Z0-9_]{4,32})",
        RegexOption.IGNORE_CASE,
    )

    // Nhom danh muc san pham chuan de bam vao 1 muc (vd Spotify, Claude API, ChatGPT Plus)
    // la gom chung tat ca cac ben ban thu do!
    private val categoryRules: List<Pair<Regex, String>> = listOf(
        Regex("""\bopenrouter\b""") to "OpenRouter API",
        Regex("""\bapi\b.*\b(?:gemini|google ai)\b|\bgemini\b.*\bapi\b""") to "Gemini API",
        Regex("""\b(?:deepseek|deep seek)\b.*\bapi\b|\bapi\b.*\bdeepseek\b""") to "DeepSeek API",
        Regex("""\b(?:claude|anthropic)\b.*\bapi\b|\bapi\b.*\banthropic\b""") to "Claude API",
        Regex("""\b(?:gpt|codex|openai)\b.*\bapi\b|\bapi\b.*\bgpt\b""") to "OpenAI API",
        Regex("""\bgrammarly\b""") to "Grammarly",
        Regex("""\bzoom\s*pro\b""") to "Zoom Pro",
        Regex("""\bapi\b.*\bclaude\b""") to "Claude API",
        Regex("""\bapi\b.*\b(?:chatgpt|codex|openai)\b|\bchatgpt\b.*\bapi\b""") to "OpenAI API",
        Regex("""\bgrok\b.*\bapi\b""") to "Grok API",
        Regex("""\b(?:admin|owner)\b.*\b(?:office|microsoft|o)\s*365\b""") to "Microsoft 365 Admin",
        Regex("""\b(?:office|microsoft|o)\s*365\b.*\b(?:admin|owner)\b""") to "Microsoft 365 Admin",
        Regex("""\bmuse\s*ai\b""") to "Muse AI",
        Regex("""\bgamma\s*ai\b""") to "Gamma AI",
        Regex("""\bwispr\s*flow\b""") to "Wispr Flow",
        Regex("""\b(?:chat\s*)?gpt\b.*\btrial\b""") to "ChatGPT Trial",
        Regex("""\bgemini\s*(?:ai\s*)?plus\b""") to "Gemini Plus",
        Regex("""\b(?:capcut|cap cut)\b.*\bteam\b""") to "CapCut Team",
        Regex("""\bcanva\b.*\bbusiness\b""") to "Canva Business",
        Regex("""\b(?:super\s*grok|grok\s*super)\b""") to "SuperGrok",
        Regex("""\bgrok\s*plus\b""") to "Grok Plus",
        Regex("""\bgrok\s*premium\b""") to "Grok Premium",
        Regex("""\b(?:higgsfield|higg)\b""") to "Higgsfield",
        Regex("""\bkling\b""") to "Kling",
        Regex("""\bheygen\b""") to "HeyGen",
        Regex("""\bdreamina\b""") to "Dreamina",
        Regex("""\bopen\s*art\b""") to "OpenArt",
        Regex("""\bmeitu\b""") to "Meitu",
        Regex("""\bwink\b""") to "Wink",
        Regex("""\bxingtu\b""") to "Xingtu",
        Regex("""\brunway\b""") to "Runway",
        Regex("""\bsuno\b""") to "Suno",
        Regex("""\bturnitin\b""") to "Turnitin",
        Regex("""\bfreepik\b""") to "Freepik",
        Regex("""\bskillshare\b""") to "Skillshare",
        Regex("""\bsurfshark\b""") to "Surfshark",
        Regex("""\bexpress\s*vpn\b""") to "ExpressVPN",
        Regex("""\bnord\s*vpn\b""") to "NordVPN",
        // API dat len truoc de "Claude API" khong bi nham vao "Claude Pro", "OpenAI API" khong nham vao "ChatGPT"
        Regex("\\b(?:claude|anthropic)\\s*api\\b|\\bclaude\\b.*\\b(?:credit|tier|balance)\\b", RegexOption.IGNORE_CASE) to "Claude API",
        Regex("\\b(?:openai|gpt|chatgpt)\\s*api\\b|\\bopenai\\b.*\\b(?:credit|tier|balance)\\b", RegexOption.IGNORE_CASE) to "OpenAI API",
        Regex("\\bopenrouter(?:\\s*api)?\\b", RegexOption.IGNORE_CASE) to "OpenRouter API",
        Regex("\\bgemini\\s*api\\b", RegexOption.IGNORE_CASE) to "Gemini API",
        Regex("""\b(?:chat\s*)?gpt\s*(?:pro)\b""") to "ChatGPT Pro",
        Regex("""\b(?:chat\s*)?gpt\s*(?:business|team)\b""") to "ChatGPT Business",
        Regex("""\b(?:chat\s*)?gpt\s*go\b""") to "ChatGPT Go",
        Regex("""\bclaude\s*max\s*(?:20\s*x|x\s*20)\b""") to "Claude Max 20x",
        Regex("""\bclaude\s*max\s*(?:5\s*x|x\s*5)\b""") to "Claude Max 5x",
        Regex("""\bclaude\s*max\b""") to "Claude Max",
        Regex("""\bclaude\s*team\b""") to "Claude Team",
        Regex("""\bcursor\s*ultra\b""") to "Cursor Ultra",
        Regex("""\bcursor\s*pro(?:\+|\s+plus\b)""") to "Cursor Pro Plus",
        Regex("""\b(?:gemini|google ai)\s*ultra\b""") to "Gemini Ultra",
        Regex("""\b(?:gemini|google ai)\s*pro\b""") to "Gemini Pro",
        Regex("""\b(?:chat\s*)?gpt\s*plus\b""") to "ChatGPT Plus",
        Regex("\\bspotify\\b", RegexOption.IGNORE_CASE) to "Spotify",
        Regex("\\bchat\\s*gpt\\b", RegexOption.IGNORE_CASE) to "ChatGPT",
        Regex("""\bveo\s*3\s*pro\b""") to "Veo 3 Pro",
        Regex("""\bveo\s*3\s*ultra\b""") to "Veo 3 Ultra",
        Regex("""\bclaude\s*pro\b""") to "Claude Pro",
        Regex("\\bclaude\\b", RegexOption.IGNORE_CASE) to "Claude",
        Regex("\\bcursor\\b", RegexOption.IGNORE_CASE) to "Cursor Pro",
        Regex("\\bwindsurf\\b", RegexOption.IGNORE_CASE) to "Windsurf Pro",
        Regex("\\bgithub\\s*copilot\\b|\\bcopilot\\s*pro\\b", RegexOption.IGNORE_CASE) to "GitHub Copilot",
        Regex("\\bgemini\\b", RegexOption.IGNORE_CASE) to "Gemini",
        Regex("\\bperplexity\\b", RegexOption.IGNORE_CASE) to "Perplexity Pro",
        Regex("\\bgrok\\b", RegexOption.IGNORE_CASE) to "Grok",
        Regex("\\bmidjourney\\b", RegexOption.IGNORE_CASE) to "Midjourney",
        Regex("\\bcanva\\b", RegexOption.IGNORE_CASE) to "Canva Pro",
        Regex("\\bcapcut\\b", RegexOption.IGNORE_CASE) to "CapCut Pro",
        Regex("\\bnetflix\\b", RegexOption.IGNORE_CASE) to "Netflix",
        Regex("\\byoutube\\b", RegexOption.IGNORE_CASE) to "YouTube Premium",
        Regex("\\badobe\\b|\\bphotoshop\\b", RegexOption.IGNORE_CASE) to "Adobe",
        Regex("\\belevenlabs\\b", RegexOption.IGNORE_CASE) to "ElevenLabs",
        Regex("\\bnotion\\b", RegexOption.IGNORE_CASE) to "Notion",
        Regex("\\bfigma\\b", RegexOption.IGNORE_CASE) to "Figma",
        Regex("\\bduolingo\\b", RegexOption.IGNORE_CASE) to "Duolingo",
        Regex("\\boffice\\s*365\\b|\\bmicrosoft\\s*365\\b", RegexOption.IGNORE_CASE) to "Microsoft 365",
        Regex("\\btelegram\\s*premium\\b", RegexOption.IGNORE_CASE) to "Telegram Premium",
        Regex("\\bdiscord\\s*nitro\\b", RegexOption.IGNORE_CASE) to "Discord Nitro",
        Regex("\\b(?:nordvpn|expressvpn|surfshark|vpn)\\b", RegexOption.IGNORE_CASE) to "VPN",
    )

    private val durationRe = Regex(
        "\\b(\\d{1,3})\\s*(thang|th|m|mo|month|months|nam|y|yr|year|years|ngay|day|days|d)\\b|" +
            "\\b(vinh vien|lifetime|tron doi)\\b",
        RegexOption.IGNORE_CASE,
    )

    // So luong credit USD cho API (vd: "10$ credit", "$50 credit", "20 USD credit", "tier 1 10$")
    private val apiCreditPrefixRe = Regex("\\$\\s*(\\d+(?:[.,]\\d{1,2})?)(?:\\s*(?:credit|credits|balance|api))?", RegexOption.IGNORE_CASE)
    private val apiCreditSuffixRe = Regex("\\b(\\d+(?:[.,]\\d{1,2})?)\\s*(?:\\$|usd|usdt)(?:\\s*(?:credit|credits|balance|api))?", RegexOption.IGNORE_CASE)
    private val packQtyRe = Regex("\\b(\\d{1,4})\\s*(acc|account|key|slot|tai khoan|tk)\\b", RegexOption.IGNORE_CASE)

    // Bat gia ban: VND (uu tien khi co ca credit USD lan gia VND!), USD/USDT
    private val usdPrefixRe = Regex("\\$\\s*(\\d+(?:[.,]\\d{1,2})?)")
    private val usdSuffixRe = Regex("\\b(\\d+(?:[.,]\\d{1,2})?)\\s*(?:\\$(?!\\w)|usdt?\\b)", RegexOption.IGNORE_CASE)
    private val vndTrShortRe = Regex("\\b(\\d+)\\s*tr\\s*(\\d{1,2})\\b", RegexOption.IGNORE_CASE)
    private val vndTrRe = Regex("\\b(\\d+(?:[.,]\\d{1,2})?)\\s*(?:tr|trieu)\\b", RegexOption.IGNORE_CASE)
    private val vndKRe = Regex("\\b(\\d+(?:[.,]\\d{1,2})?)\\s*k\\b", RegexOption.IGNORE_CASE)
    private val vndFullRe = Regex("\\b(\\d{1,3}(?:[.,]\\d{3})+)\\s*(?:d|dong|vnd)?\\b", RegexOption.IGNORE_CASE)
    private val vndPlainRe = Regex("\\b(\\d{4,8})\\s*(?:d|dong|vnd)\\b", RegexOption.IGNORE_CASE)

    private val outOfStockRe = Regex("\\b(?:het hang|het so luong|khong con hang|out of stock|sold out|tam het|het kho)\\b", RegexOption.IGNORE_CASE)
    private val inStockRe = Regex("\\b(?:con hang|in stock|san hang|co hang)\\b", RegexOption.IGNORE_CASE)

    fun isShopSource(pkg: String) = pkg == ShopLinks.ZALO || isTelegram(pkg)

    fun isTelegram(pkg: String): Boolean {
        val p = pkg.lowercase()
        return p.contains("telegram") ||
            p.contains("challegram") ||
            p.contains("nekogram") ||
            p.contains("nekox") ||
            p.contains("ayugram") ||
            p.contains("exteragram") ||
            p.contains("cherrygram") ||
            p.contains("forkgram") ||
            p.contains("vidogram") ||
            p.contains("biftogram")
    }

    fun extractUsername(text: String): String? {
        val m = usernameRe.find(text) ?: return null
        val u = m.groupValues[1].ifBlank { m.groupValues[2] }.trim()
        return u.takeIf { it.length >= 4 }
    }

    private val planPrefix = Regex("""\b(?:gia|price|goi|plan|thang|nam|ngay)\b""")
    private val perMonth = Regex("""(?:/|per\s+)\s*(?:thang|month|mo|th)\b""")
    private val perYear = Regex("""(?:/|per\s+)\s*(?:nam|year|yr)\b""")
    private val separator = Regex("""[;|•]""")
    private val unrelated = Regex("""\b(?:stk|so du|nap tien|rut tien|ma don|don hang|chuyen khoan|balance remaining|payment received)\b""")
    private val sharing = Regex("""\b(?:share|shared|dung chung|dung ghep)\b""")
    private val privatePlan = Regex("""\b(?:private|dung rieng|ca nhan)\b""")

    fun hasProduct(text: String) = detectCategoryInText(text) != null
    fun isPlanLabel(text: String): Boolean {
        val f = Folding.fold(text)
        return durationRe.containsMatchIn(f) || planPrefix.containsMatchIn(f)
    }

    fun looksLikeShop(pkg: String, title: String, body: String): Boolean {
        if (!isShopSource(pkg)) return false
        val fTitle = Folding.fold(title)
        val fBody = Folding.fold(ShopLinks.withoutUrls(body)).replace("₫", "d")
        val hasPrice = parseVndPrice(fBody) != null || parseUsdPrice(fBody) != null
        if (!hasPrice) return false
        if (pkg == ShopLinks.ZALO && !shopTitleCueRe.containsMatchIn(fTitle) &&
            !Regex("""\b(?:gia ban|bang gia|ton kho|mua ngay|con hang|het hang)\b""").containsMatchIn(fBody)) return false
        return hasProduct(body) || hasProduct(title) ||
            shopTitleCueRe.containsMatchIn(fTitle) || shopBodyCueRe.containsMatchIn(fBody)
    }

    private val priceTag = Regex("""(?m)^[^\p{L}\d\n]{0,16}(?:gia(?: ban)?|price)\s*[:：][ \t]*(.+)$""")
    private val inventory = Regex("""\b(?:ton kho(?: hien tai)?|kho(?: hien tai)?|tong con|stock|available|so luong(?: con lai)?|con lai|con)\s*[:：]\s*(?:con\s*)?([0-9][0-9,.]*)""")
    private val zeroStock = Regex("""\b(?:con(?: lai)?|ton kho|kho|so luong con lai|stock)\s*[:：]?\s*0+\b(?![.,]\d)|\bso luong con lai\s*[:：]\s*(?:da )?het\b""")

    fun reportsSoldOut(folded: String) = outOfStockRe.containsMatchIn(folded) || zeroStock.containsMatchIn(folded)

    internal fun teamRole(text: String): String = when {
        Regex("""\b(?:admin|owner)\b""").containsMatchIn(text) -> "Admin"
        Regex("""\b(?:slot|member)\b""").containsMatchIn(text) -> "Slot"
        else -> ""
    }
    private val warranty = Regex("""\b(?:bh|bao hanh|warranty)\s*[:\-]?\s*\d+\s*(?:ngay|thang|days?|months?|[dh])\b|\b\d+[- ](?:day|hour)s? warranty\b""")
    private val range = Regex("""\b(\d{1,3})\s*[-–—~]\s*(\d{1,3})\s*(days?|ngay|d|months?|thang|th)\b""")
    private val tier = Regex("""\b(?:s?vip\+?|creator|premium|ultra|team|pro|max|plus|one|standard|basic)(?!\w)""")
    private val quota = Regex("""\b\d+(?:[.,]\d+)?(?:k\d*|m|b)?(?:\s*[-–]\s*\d+(?:k\d*)?)?\s*(?:credits?|cre|tokens?|videos?|gb|tb)\b|\b\d+k\d*(?:\s*[-–]\s*\d+k\d*)?\b""")
    private val tiered = setOf("Meitu", "Wink", "Xingtu", "Kling", "HeyGen", "Dreamina", "Higgsfield", "Runway", "Suno", "OpenArt", "Freepik", "Surfshark", "Gamma AI", "Wispr Flow")
    private val education = Regex("""\b(?:k[- ]?12|edu|education|student|sinh vien|hoc sinh)\b""")
    private val codePlan = Regex("""\b(?:cdk|code|link)\b""")

    private val buttonPrice = Regex("""(?i)^\s*(.{2,180}?)\s*[-–—:|]\s*(\d+(?:[.,]\d{1,2})?\s*USDT?)\s*\((?:Kho|Stock):\s*([\d,.]+)\)\s*$""")
    private val productLabel = Regex("""(?:^|\s)san pham\s*[:：]""")

    private val inlineField = Regex("""(?i)[ \t]+(?=(?:[^\p{L}\p{N}\s]{0,6}[ \t]*)?(?:thêm|added|tồn kho(?: hiện tại)?|kho hiện tại|tổng còn|current stock|stock|giá(?: bán)?|price)[ \t]*[:：])""")
    private val receipt = Regex("""\b(?:don hang hoan tat|purchase complete|thanh toan thanh cong|ma don hang|payment received)\b|khach hang\s*:""")
    private val restockOnly = Regex("""\b(?:da them|restocked|just added)\b.*\b(?:san pham|products?|items?)\b""")

    fun isPriceButton(label: String) = buttonPrice.matches(label.trim())

    // A stock alert has one labelled selling price. Numbers in its heading are quotas, never prices.
    private fun stockAlert(body: String, user: String?): List<ParsedShopOffer>? {
        val expanded = inlineField.replace(body, "\n")
        if ('\n' !in expanded) return null
        val folded = Folding.fold(expanded.replace("₫", "đ"))
        val count = inventory.find(folded)?.groupValues?.get(1)
        val tag = priceTag.findAll(folded).singleOrNull() ?: return null
        if (unrelated.containsMatchIn(folded)) return emptyList()
        val index = folded.take(tag.range.first).count { it == '\n' }
        val lines = expanded.lines()
        val before = lines.take(index)
        if (count == null && (before.none { hasProduct(it) } || before.any {
                hasProduct(it) && hasPrice(Folding.fold(it)) && !quota.containsMatchIn(Folding.fold(it))
            } || lines.drop(index + 1).any { hasProduct(it) && hasPrice(Folding.fold(it)) })) return null
        val title = (before.lastOrNull { productLabel.containsMatchIn(Folding.fold(it)) }
            ?: before.lastOrNull { hasProduct(it) })?.trim() ?: return emptyList()
        return stockQuote(title, tag.groupValues[1], user, count, folded,
            (title.take(145) + " · " + lines[index].trim()).take(200))
    }

    // A bot's selection and restock alert must use the same plan key, including quota and payment method.
    private fun stockQuote(
        title: String, price: String?, user: String?, count: String?, folded: String, original: String,
    ): List<ParsedShopOffer> {
        val category = detectCategoryInText(title) ?: return emptyList()
        val plan = Folding.fold(title).let { if ("API" in category) it else it.replace(warranty, "") }
        val name = buildString {
            append(category)
            if (category in tiered) tier.find(plan)?.let { append(" " + it.value.uppercase().replace("+", " Plus")) }
            if (codePlan.containsMatchIn(plan)) append(" · Mã/link")
            if (category == "Turnitin" && plan.contains("no ai")) append(" · Không AI")
            if (category == "Turnitin" && plan.contains("have ai")) append(" · Có AI")
            if (education.containsMatchIn(plan)) append(" · Edu")
            if (!category.contains("API")) quota.find(plan)?.let { append(" · " + it.value.replace(" ", "")) }
        }
        val offer = parseSingleLine(price.orEmpty(), user, name, plan, soldNotice = price == null)
            ?: return emptyList()
        val empty = count?.none { it in '1'..'9' } == true || reportsSoldOut(folded)
        val option = when {
            Regex("""\bupi\b""").containsMatchIn(plan) -> "UPI"
            Regex("""\bpix(?:pay)?\b""").containsMatchIn(plan) -> "PIX"
            Regex("""\bapple\s*pay\b""").containsMatchIn(plan) -> "Apple Pay"
            Regex("""\b(?:google|gg)\s*pay\b""").containsMatchIn(plan) -> "Google Pay"
            else -> ""
        }
        return listOf(offer.copy(
            planDuration = if (option.isBlank()) offer.planDuration else offer.planDuration.ifBlank { "Chưa rõ hạn" } + " · " + option,
            stockStatus = when {
                empty -> "Hết hàng"
                count != null || inStockRe.containsMatchIn(folded) -> "Còn hàng"
                else -> ""
            },
            rawLine = original
        ))
    }

    // Only known products in automatic scans. Explicitly selected shops can use custom labels.
    fun parseOffers(body: String, convTitle: String = "", knownOnly: Boolean = false): List<ParsedShopOffer> {
        val clean = ShopLinks.withoutUrls(body).replace("₫", "đ")
        val quotes = parseText(clean, convTitle, knownOnly)
        if (!body.contains("https://")) return quotes
        return quotes.map { it.copy(saleUrl = ShopLinks.productUrl(body, it.rawLine, quotes.size == 1)) }
    }

    private fun parseText(body: String, convTitle: String, knownOnly: Boolean): List<ParsedShopOffer> {
        val full = Folding.fold(body)
        if (knownOnly && receipt.containsMatchIn(full)) return emptyList()
        val globalUser = extractUsername(body) ?: extractUsername(convTitle)
        if (body.contains("USD", ignoreCase = true) && body.contains('(')) {
            val normalized = body.lines().map { buttonPrice.matchEntire(it) }
            if (normalized.any { it != null }) {
                val rows = body.lines()
                return normalized.flatMapIndexed { i, match ->
                    if (match == null) parseOffers(rows[i], convTitle, knownOnly = true)
                    else {
                        val (title, price, count) = match.destructured
                        stockAlert("$title\nPrice: $price\nStock: $count", globalUser).orEmpty()
                    }
                }.distinct()
            }
        }
        // A bot selection may contain a price on the title and a separate stock field.
        // Ignore the product description below it, which can mention other plans or prices.
        val summary = if ("ban da chon" in full) body.substringBefore("Mô tả:").substringBefore("Description:") else body
        stockAlert(summary, globalUser)?.let { return it }
        val statusText = Folding.fold(summary)
        val count = inventory.find(statusText)?.groupValues?.get(1)
        val soldOut = reportsSoldOut(statusText)
        if (soldOut || count != null) {
            val title = summary.lines().filter { hasProduct(it) }.singleOrNull()?.trim()
            if (title != null && !unrelated.containsMatchIn(statusText) && !priceTag.containsMatchIn(statusText)) {
                val label = Folding.fold(title)
                val split = Regex("""^(.+)\s+[-–—]\s+([0-9$][^\n]*)$""").matchEntire(title)
                if (split != null && hasPrice(Folding.fold(split.groupValues[2]))) {
                    return stockQuote(split.groupValues[1], Folding.fold(split.groupValues[2].replace("₫", "đ")),
                        globalUser, count, statusText, summary.trim().take(200))
                }
                val unpriced = !hasPrice(label)
                if (unpriced && soldOut) {
                    return stockQuote(title, null, globalUser, count, statusText, summary.trim().take(200))
                }
                if (!unpriced) {
                    val offer = parseSingleLine(title, globalUser)
                    if (offer != null) return listOf(offer.copy(
                        stockStatus = if (soldOut || count?.none { it in '1'..'9' } == true) "Hết hàng" else "Còn hàng",
                        rawLine = summary.trim().take(200)
                    ))
                }
            }
        }
        if (knownOnly && restockOnly.containsMatchIn(full) && !full.contains("gia:") &&
            !full.contains("price:") && !full.contains('$') && !full.contains("usd") &&
            !full.contains("vnd") && !Regex("""\d\s*[đ₫]""").containsMatchIn(body)) return emptyList()
        val results = mutableListOf<ParsedShopOffer>()
        var header = detectCategoryInText(convTitle)
        var headerPlan = ""
        for (raw in body.lineSequence()) {
            val line = raw.trim().replace('\u00a0', ' ').replace("₫", "đ")
            if (line.isBlank()) continue
            val pieces = separator.split(line)
            // Keep "Claude Pro | 1 tháng | 120k" together, split independent priced columns.
            val separate = Regex("""\s+[-–—]\s+""").split(line)
            val rows = if (separate.size > 1 && separate.all { hasProduct(it) && hasPrice(Folding.fold(it)) }) separate
                else if (pieces.size > 1 && pieces.count { hasPrice(Folding.fold(it)) } > 1 &&
                !(line.contains('$') && (Folding.fold(line).contains("credit") || hasProduct(line) && pieces.count { hasProduct(it) } == 1))) pieces else listOf(line)
            for (piece in rows) {
                val row = piece.trim()
                val folded = Folding.fold(row)
                if (unrelated.containsMatchIn(folded)) continue
                val cat = detectCategoryInText(row)
                val priced = hasPrice(if (cat?.contains("API") == true) ApiPlan.saleText(folded) else folded)
                if (cat != null) {
                    header = cat
                    headerPlan = if (!priced) folded else ""
                }
                if (!priced || (knownOnly && header == null)) continue
                if (cat == null && knownOnly && !isPlanLabel(row) && !folded.contains("credit") &&
                    !Regex("""^[\s\p{So}*+>\-:$\d]""").containsMatchIn(folded)) continue
                val offer = parseSingleLine(row, globalUser, header, headerPlan) ?: continue
                results += offer
            }
        }
        return results.distinctBy { listOf(it.productKey, it.planDuration, it.priceVnd, it.unitLabel) }
    }

    private fun hasPrice(text: String) = parseVndPrice(text) != null || parseUsdPrice(text) != null

    private fun detectCategoryInText(raw: String): String? {
        if (raw.isBlank()) return null
        val folded = Folding.fold(raw)
        return categoryRules.firstNotNullOfOrNull { (re, label) ->
            if (re.containsMatchIn(folded)) label else null
        } ?: if (Regex("""\bapi\b""").containsMatchIn(folded)) "API khác" else null
    }

    private fun parseSingleLine(
        rawLine: String,
        fallbackUser: String?,
        inheritedCategory: String? = null,
        headerPlan: String = "",
        soldNotice: Boolean = false,
    ): ParsedShopOffer? {
        val folded = Folding.fold(rawLine)

        // 1) Phan biet gia ban VND vs dung luong credit USD (vd: "Claude API 10$ credit - 180k")
        val vndPrice = parseVndPrice(folded)
        val isApiLine = folded.contains("api") || folded.contains("credit") || folded.contains("balance") ||
            (inheritedCategory?.contains("API", ignoreCase = true) == true)

        val usdPrice = parseUsdPrice(if (isApiLine) ApiPlan.saleText(folded) else folded)
        val quotaText = if (isApiLine) ApiPlan.explicitCredit("$headerPlan $folded") else null
        val price: Pair<Long, String>
        var apiCreditUsd: Double? = quotaText?.let { parseCreditUsdAmount(it) }

        if (soldNotice) {
            price = 0L to "Không báo giá"
        } else if (vndPrice != null) {
            price = vndPrice
            val creditVal = apiCreditUsd ?: parseCreditUsdAmount(folded)
                ?: if (inheritedCategory?.endsWith("API") == true) parseCreditUsdAmount(headerPlan) else null
            if (creditVal != null && creditVal > 0.0 && isApiLine) {
                apiCreditUsd = creditVal
            }
        } else if (usdPrice != null) {
            if (isApiLine && quotaText == null && (folded.contains("credit") || folded.contains("balance"))) return null
            if (isApiLine && apiCreditUsd == null) apiCreditUsd = parseCreditUsdAmount(headerPlan)
            price = usdPrice
        } else {
            return null
        }

        if (!soldNotice && price.first !in 1_000L..500_000_000L) return null

        val planText = "$folded $headerPlan".replace(warranty, "")
        val durationInfo = parseDurationInfo(if (isApiLine) ApiPlan.stripQuota(planText) else planText)
        val stock = when {
            reportsSoldOut(folded) -> "Hết hàng"
            inStockRe.containsMatchIn(folded) -> "Còn hàng"
            else -> ""
        }
        val username = extractUsername(rawLine) ?: fallbackUser

        // 2) Chuan hoa ten danh muc san pham: uu tien khop tren dong -> thua ke tu tieu de -> text sach
        val directCat = categoryRules.firstNotNullOfOrNull { (re, label) ->
            if (re.containsMatchIn(folded)) label else null
        }
        val baseCategory = directCat
            ?: inheritedCategory
            ?: extractFallbackProductName(rawLine).take(48)

        if (baseCategory.length < 2) return null
        val role = if (baseCategory == "ChatGPT Business") teamRole("$headerPlan $folded") else ""
        val categoryName = when {
            role.isNotEmpty() -> "$baseCategory · $role"
            sharing.containsMatchIn(folded) || sharing.containsMatchIn(headerPlan) -> "$baseCategory · Dùng chung"
            privatePlan.containsMatchIn(folded) || privatePlan.containsMatchIn(headerPlan) -> "$baseCategory · Cá nhân"
            else -> baseCategory
        }

        val details = if (baseCategory.contains("API")) ApiPlan.details("$headerPlan $folded", apiCreditUsd) else ""
        val productKey = Folding.fold(categoryName)
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim() + if (details.isBlank()) "" else "|$details"
        if (productKey.isBlank()) return null

        // 3) Tinh gia theo TUNG DON VI (unitPriceVnd) de xep dung ben ban re nhat!
        val unitCalc = computeUnitPrice(
            priceVnd = price.first,
            apiCreditUsd = apiCreditUsd,
            durationMonths = durationInfo?.months,
            durationLabel = durationInfo?.label.orEmpty(),
            folded = folded,
        )

        val planLabel = when {
            apiCreditUsd != null -> {
                val cStr = if (apiCreditUsd % 1.0 == 0.0) apiCreditUsd.toInt().toString() else apiCreditUsd.toString()
                listOfNotNull(durationInfo?.label, "${cStr}$ credit").joinToString(" · ")
            }
            durationInfo != null -> durationInfo.label
            unitCalc.qty > 1.0 -> "${unitCalc.qty.toInt()} ${unitCalc.label}"
            else -> ""
        }

        return ParsedShopOffer(
            productName = categoryName,
            productKey = productKey,
            planDuration = planLabel,
            priceVnd = price.first,
            priceDisplay = price.second,
            unitQty = unitCalc.qty,
            unitLabel = unitCalc.label,
            unitPriceVnd = unitCalc.unitPriceVnd,
            unitPriceDisplay = if (soldNotice) "" else "${formatVnd(unitCalc.unitPriceVnd)} / ${unitCalc.label}",
            stockStatus = stock,
            shopUsername = username,
            rawLine = if (headerPlan.isNotBlank() && isApiLine) "$headerPlan · $rawLine".take(240) else rawLine.take(200),
        )
    }

    private data class DurationInfo(val label: String, val months: Double?)
    private data class UnitCalc(val qty: Double, val label: String, val unitPriceVnd: Long)

    private fun computeUnitPrice(
        priceVnd: Long,
        apiCreditUsd: Double?,
        durationMonths: Double?,
        durationLabel: String,
        folded: String,
    ): UnitCalc {
        if (apiCreditUsd != null && apiCreditUsd > 0.0) {
            val perDollar = (priceVnd.toDouble() / apiCreditUsd).roundToLong().coerceAtLeast(1L)
            return UnitCalc(qty = apiCreditUsd, label = "1$ credit", unitPriceVnd = perDollar)
        }
        if (durationMonths != null && durationMonths > 0.0) {
            val perMonth = (priceVnd.toDouble() / durationMonths).roundToLong().coerceAtLeast(1L)
            return UnitCalc(qty = durationMonths, label = "tháng", unitPriceVnd = perMonth)
        }
        if (durationLabel == "Vĩnh viễn") {
            return UnitCalc(qty = 1.0, label = "trọn đời", unitPriceVnd = priceVnd)
        }
        if (durationLabel.isNotBlank()) return UnitCalc(1.0, "gói $durationLabel", priceVnd)
        packQtyRe.find(folded)?.let { m ->
            val q = m.groupValues[1].toDoubleOrNull()
            val lbl = m.groupValues[2].lowercase().let { if (it == "tai khoan" || it == "tk" || it == "account") "acc" else it }
            if (q != null && q > 1.0) {
                val perUnit = (priceVnd.toDouble() / q).roundToLong().coerceAtLeast(1L)
                return UnitCalc(qty = q, label = lbl, unitPriceVnd = perUnit)
            }
        }
        return UnitCalc(qty = 1.0, label = "gói", unitPriceVnd = priceVnd)
    }

    private fun parseCreditUsdAmount(folded: String): Double? {
        apiCreditPrefixRe.find(folded)?.let { m ->
            return m.groupValues[1].replace(',', '.').toDoubleOrNull()
        }
        apiCreditSuffixRe.find(folded)?.let { m ->
            return m.groupValues[1].replace(',', '.').toDoubleOrNull()
        }
        return null
    }

    private fun extractFallbackProductName(rawLine: String): String {
        val cleaned = rawLine
            .replace(Regex("^[\\p{So}\\p{Sk}•▪▫▸►🔥⚡✅💎📦🛒✨\\-*\\s]+"), "")
            .replace(Regex("https?://\\S+"), "")
            .replace(Regex("@[a-zA-Z0-9_]+"), "")
            .trim()
        val beforeSep = cleaned.split(Regex("\\s*(?::|–|—|\\||->|=>|gia\\b|price\\b)", RegexOption.IGNORE_CASE))
            .firstOrNull { it.trim().length >= 3 }
            ?: cleaned
        return beforeSep
            .replace(Regex("\\b\\d+(?:[.,]\\d+)?\\s*(?:k|tr|trieu|d|đ|vnd|usd|usdt)\\b", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\$\\s*\\d+(?:[.,]\\d+)?"), "")
            .trim(' ', '-', ':', '|', '/', '(', ')')
    }

    private fun parseDurationInfo(folded: String): DurationInfo? {
        range.find(folded)?.let { return DurationInfo(it.value, null) }
        val m = durationRe.find(folded.replace(vndFullRe, "").replace(vndPlainRe, "")) ?: return when {
            perMonth.containsMatchIn(folded) -> DurationInfo("1 tháng", 1.0)
            perYear.containsMatchIn(folded) -> DurationInfo("1 năm", 12.0)
            else -> null
        }
        if (m.groupValues[3].isNotBlank()) return DurationInfo("Vĩnh viễn", null)
        val n = m.groupValues[1].toIntOrNull() ?: return null
        if (n <= 0) return null
        val u = m.groupValues[2].lowercase()
        return when {
            u.startsWith("th") || u == "m" || u.startsWith("mo") -> DurationInfo("$n tháng", n.toDouble())
            (u.startsWith("n") && u != "ngay") || u.startsWith("y") -> DurationInfo("$n năm", n * 12.0)
            else -> DurationInfo("$n ngày", n.toDouble() / 30.0)
        }
    }

    internal fun parseVndPrice(text: String): Pair<Long, String>? {
        val folded = ApiPlan.stripUsage(text).replace(Regex("""\b\d+(?:[.,]\d+)?k\s*(?:credits?|cre|tokens?|videos?|gb|tb)\b"""), " ")
        vndTrShortRe.find(folded)?.let { m ->
            val whole = m.groupValues[1].toLongOrNull() ?: return@let
            val fracStr = m.groupValues[2]
            val fracMul = if (fracStr.length == 1) 100_000L else 10_000L
            val vnd = whole * 1_000_000L + (fracStr.toLongOrNull() ?: 0L) * fracMul
            return vnd to formatVnd(vnd)
        }
        vndTrRe.find(folded)?.let { m ->
            val v = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return@let
            val vnd = (v * 1_000_000.0).roundToLong()
            return vnd to formatVnd(vnd)
        }
        vndKRe.find(folded)?.let { m ->
            val v = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return@let
            val vnd = (v * 1_000.0).roundToLong()
            return vnd to formatVnd(vnd)
        }
        vndFullRe.find(folded)?.let { m ->
            val digits = m.groupValues[1].replace(".", "").replace(",", "").toLongOrNull() ?: return@let
            return digits to formatVnd(digits)
        }
        vndPlainRe.find(folded)?.let { m ->
            val digits = m.groupValues[1].toLongOrNull() ?: return@let
            return digits to formatVnd(digits)
        }
        return null
    }

    internal fun parseUsdPrice(folded: String): Pair<Long, String>? {
        usdPrefixRe.find(folded)?.let { m ->
            val v = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return@let
            if (v > 0) {
                val vnd = (v * USD_TO_VND).roundToLong()
                return vnd to "\$${m.groupValues[1]} (~${formatShortVnd(vnd)})"
            }
        }
        usdSuffixRe.find(folded)?.let { m ->
            val v = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return@let
            if (v > 0) {
                val vnd = (v * USD_TO_VND).roundToLong()
                return vnd to "\$${m.groupValues[1]} (~${formatShortVnd(vnd)})"
            }
        }
        return null
    }

    fun formatVnd(vnd: Long): String {
        val s = vnd.toString()
        val sb = StringBuilder()
        var count = 0
        for (i in s.length - 1 downTo 0) {
            if (count > 0 && count % 3 == 0) sb.append('.')
            sb.append(s[i])
            count++
        }
        return sb.reverse().toString() + "đ"
    }

    private fun formatShortVnd(vnd: Long): String =
        if (vnd >= 1_000_000L) String.format("%.1ftr", vnd / 1_000_000.0)
        else "${vnd / 1_000L}k"
}
