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
        // API dat len truoc de "Claude API" khong bi nham vao "Claude Pro", "OpenAI API" khong nham vao "ChatGPT"
        Regex("\\b(?:claude|anthropic)\\s*api\\b|\\bclaude\\b.*\\b(?:credit|tier|balance)\\b", RegexOption.IGNORE_CASE) to "Claude API",
        Regex("\\b(?:openai|gpt|chatgpt)\\s*api\\b|\\bopenai\\b.*\\b(?:credit|tier|balance)\\b", RegexOption.IGNORE_CASE) to "OpenAI API",
        Regex("\\bopenrouter(?:\\s*api)?\\b", RegexOption.IGNORE_CASE) to "OpenRouter API",
        Regex("\\bgemini\\s*api\\b", RegexOption.IGNORE_CASE) to "Gemini API",
        Regex("\\bspotify\\b", RegexOption.IGNORE_CASE) to "Spotify",
        Regex("\\bchat\\s*gpt\\b", RegexOption.IGNORE_CASE) to "ChatGPT Plus",
        Regex("\\bclaude\\b", RegexOption.IGNORE_CASE) to "Claude Pro",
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
        "\\b(\\d{1,2})\\s*(thang|th|m|mo|month|months|nam|y|yr|year|years|ngay|day|days)\\b|" +
            "\\b(vinh vien|lifetime|tron doi)\\b",
        RegexOption.IGNORE_CASE,
    )

    // So luong credit USD cho API (vd: "10$ credit", "$50 credit", "20 USD credit", "tier 1 10$")
    private val apiCreditPrefixRe = Regex("\\$\\s*(\\d+(?:[.,]\\d{1,2})?)(?:\\s*(?:credit|credits|balance|api))?", RegexOption.IGNORE_CASE)
    private val apiCreditSuffixRe = Regex("\\b(\\d+(?:[.,]\\d{1,2})?)\\s*(?:\\$|usd|usdt)(?:\\s*(?:credit|credits|balance|api))?", RegexOption.IGNORE_CASE)
    private val packQtyRe = Regex("\\b(\\d{1,4})\\s*(acc|account|key|slot|tai khoan|tk)\\b", RegexOption.IGNORE_CASE)

    // Bat gia ban: VND (uu tien khi co ca credit USD lan gia VND!), USD/USDT
    private val usdPrefixRe = Regex("\\$\\s*(\\d+(?:[.,]\\d{1,2})?)")
    private val usdSuffixRe = Regex("\\b(\\d+(?:[.,]\\d{1,2})?)\\s*(?:\\$|usd|usdt)\\b", RegexOption.IGNORE_CASE)
    private val vndTrShortRe = Regex("\\b(\\d+)\\s*tr\\s*(\\d{1,2})\\b", RegexOption.IGNORE_CASE)
    private val vndTrRe = Regex("\\b(\\d+(?:[.,]\\d{1,2})?)\\s*(?:tr|trieu)\\b", RegexOption.IGNORE_CASE)
    private val vndKRe = Regex("\\b(\\d+(?:[.,]\\d{1,2})?)\\s*k\\b", RegexOption.IGNORE_CASE)
    private val vndFullRe = Regex("\\b(\\d{1,3}(?:[.,]\\d{3})+)\\s*(?:d|dong|vnd)?\\b", RegexOption.IGNORE_CASE)
    private val vndPlainRe = Regex("\\b(\\d{4,8})\\s*(?:d|dong|vnd)\\b", RegexOption.IGNORE_CASE)

    private val outOfStockRe = Regex("\\b(?:het hang|out of stock|sold out|tam het)\\b", RegexOption.IGNORE_CASE)
    private val inStockRe = Regex("\\b(?:con hang|in stock|restock|san hang|co hang|con \\d+)\\b", RegexOption.IGNORE_CASE)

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

    fun looksLikeShop(pkg: String, title: String, body: String): Boolean {
        if (!isTelegram(pkg)) return false
        val fTitle = Folding.fold(title)
        val fBody = Folding.fold(body)
        val hasPrice = parseVndPrice(fBody) != null || parseUsdPrice(fBody) != null
        if (!hasPrice) return false
        return shopTitleCueRe.containsMatchIn(fTitle) || shopBodyCueRe.containsMatchIn(fBody)
    }

    fun parseOffers(body: String, convTitle: String = ""): List<ParsedShopOffer> {
        val globalUser = extractUsername(body) ?: extractUsername(convTitle)
        val lines = body.lines().map { it.trim() }.filter { it.length >= 3 }
        val results = mutableListOf<ParsedShopOffer>()

        // Theo doi tieu de san pham o dong truoc (vd dong 1: "🎵 SPOTIFY PREMIUM", dong 2: "1 thang - 30k")
        var currentHeaderCategory: String? = detectCategoryInText(convTitle)

        for (line in lines) {
            val foldedLine = Folding.fold(line)
            val lineCat = detectCategoryInText(line)
            val hasPrice = parseVndPrice(foldedLine) != null || parseUsdPrice(foldedLine) != null

            if (lineCat != null && !hasPrice) {
                currentHeaderCategory = lineCat
                continue
            }
            if (lineCat != null && hasPrice) {
                currentHeaderCategory = lineCat
            }

            val offer = parseSingleLine(line, globalUser, currentHeaderCategory)
            if (offer != null) {
                results += offer
                if (results.size >= 15) break
            }
        }

        if (results.isEmpty()) {
            val single = parseSingleLine(lines.joinToString(" · "), globalUser, currentHeaderCategory)
            if (single != null) results += single
        }

        return results.distinctBy { "${it.productKey}|${it.priceVnd}|${it.unitPriceVnd}" }
    }

    private fun detectCategoryInText(raw: String): String? {
        if (raw.isBlank()) return null
        val folded = Folding.fold(raw)
        return categoryRules.firstNotNullOfOrNull { (re, label) ->
            if (re.containsMatchIn(folded)) label else null
        }
    }

    private fun parseSingleLine(
        rawLine: String,
        fallbackUser: String?,
        inheritedCategory: String? = null,
    ): ParsedShopOffer? {
        val folded = Folding.fold(rawLine)

        // 1) Phan biet gia ban VND vs dung luong credit USD (vd: "Claude API 10$ credit - 180k")
        val vndPrice = parseVndPrice(folded)
        val usdPrice = parseUsdPrice(folded)
        val isApiLine = folded.contains("api") || folded.contains("credit") || folded.contains("balance") ||
            (inheritedCategory?.contains("API", ignoreCase = true) == true)

        val price: Pair<Long, String>
        var apiCreditUsd: Double? = null

        if (vndPrice != null) {
            price = vndPrice
            val creditVal = parseCreditUsdAmount(folded)
            if (creditVal != null && creditVal > 0.0 && (isApiLine || folded.contains("credit") || folded.contains("$"))) {
                apiCreditUsd = creditVal
            }
        } else if (usdPrice != null) {
            price = usdPrice
        } else {
            return null
        }

        if (price.first < 1_000L || price.first > 500_000_000L) return null

        val durationInfo = parseDurationInfo(folded)
        val stock = when {
            outOfStockRe.containsMatchIn(folded) -> "Hết hàng"
            inStockRe.containsMatchIn(folded) -> "Còn hàng"
            else -> ""
        }
        val username = extractUsername(rawLine) ?: fallbackUser

        // 2) Chuan hoa ten danh muc san pham: uu tien khop tren dong -> thua ke tu tieu de -> text sach
        val directCat = categoryRules.firstNotNullOfOrNull { (re, label) ->
            if (re.containsMatchIn(folded)) label else null
        }
        val categoryName = directCat
            ?: inheritedCategory
            ?: extractFallbackProductName(rawLine).take(48)

        if (categoryName.length < 2) return null

        val productKey = Folding.fold(categoryName)
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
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
                "${cStr}$ credit"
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
            unitPriceDisplay = "${formatVnd(unitCalc.unitPriceVnd)} / ${unitCalc.label}",
            stockStatus = stock,
            shopUsername = username,
            rawLine = rawLine.take(200),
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
        val m = durationRe.find(folded) ?: return null
        if (m.groupValues[3].isNotBlank()) return DurationInfo("Vĩnh viễn", null)
        val n = m.groupValues[1].toIntOrNull() ?: return null
        if (n <= 0) return null
        val u = m.groupValues[2].lowercase()
        return when {
            u.startsWith("th") || u == "m" || u.startsWith("mo") -> DurationInfo("$n tháng", n.toDouble())
            (u.startsWith("n") && u != "ngay") || u.startsWith("y") -> DurationInfo("$n năm", n * 12.0)
            else -> DurationInfo("$n ngày", (n.toDouble() / 30.0).coerceAtLeast(0.05))
        }
    }

    internal fun parseVndPrice(folded: String): Pair<Long, String>? {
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
