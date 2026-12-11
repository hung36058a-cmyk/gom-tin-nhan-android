package com.inboxbrain.app.domain

import com.inboxbrain.app.core.Folding
import kotlin.math.roundToLong

data class ParsedShopOffer(
    val productName: String,
    val productKey: String,
    val planDuration: String,
    val priceVnd: Long,
    val priceDisplay: String,
    val stockStatus: String,
    val shopUsername: String?,
    val rawLine: String,
)

// Bo boc san pham & gia cho cac shop/bot Telegram ban acc, API, goi SaaS gia re.
// Chay thuan Kotlin, khong can ket noi API rieng cua tung shop.
object ShopPriceParser {
    const val USD_TO_VND = 25_500L

    private val telegramPkgs = setOf(
        "org.telegram.messenger",
        "org.telegram.messenger.web",
        "org.thunderdog.challegram",
    )

    private val shopTitleCueRe = Regex(
        "\\b(?:bot|shop|store|acc|account|saas|premium|api|key|kho|gia re|digital|license|market)\\b",
        RegexOption.IGNORE_CASE,
    )

    private val shopBodyCueRe = Regex(
        "\\b(?:restock|con hang|in stock|het hang|out of stock|bao hanh|warranty|slot|acc|account|" +
            "chinh chu|cap san|nang cap|upgrade|api|credit|key|mua ngay|order|bot|t\\.me/|/start|" +
            "chatgpt|claude|cursor|canva|capcut|netflix|spotify|youtube|gemini|copilot|perplexity|" +
            "midjourney|grok|notion|adobe|figma|office|microsoft 365|windsurf|elevenlabs|runway|kling|veo)\\b",
        RegexOption.IGNORE_CASE,
    )

    private val usernameRe = Regex(
        "(?:https?://)?t\\.me/([a-zA-Z0-9_]{4,32})|@([a-zA-Z0-9_]{4,32})",
        RegexOption.IGNORE_CASE,
    )

    // Cac ten san pham SaaS / API quen thuoc de gom chung productKey chinh xac
    private val knownProducts: List<Pair<Regex, String>> = listOf(
        Regex("\\bchat\\s*gpt\\s*(?:pro|team|business|plus)?\\b", RegexOption.IGNORE_CASE) to "ChatGPT",
        Regex("\\bclaude\\s*(?:max|pro|team|api)?\\b", RegexOption.IGNORE_CASE) to "Claude",
        Regex("\\bcursor\\s*(?:ultra|pro|business)?\\b", RegexOption.IGNORE_CASE) to "Cursor",
        Regex("\\bwindsurf\\s*(?:pro)?\\b", RegexOption.IGNORE_CASE) to "Windsurf",
        Regex("\\bgithub\\s*copilot\\b|\\bcopilot\\s*pro\\b", RegexOption.IGNORE_CASE) to "GitHub Copilot",
        Regex("\\bgemini\\s*(?:ultra|advanced|pro|ai)?\\b", RegexOption.IGNORE_CASE) to "Gemini",
        Regex("\\bperplexity\\s*(?:pro|max)?\\b", RegexOption.IGNORE_CASE) to "Perplexity",
        Regex("\\bgrok\\s*(?:super|pro|premium)?\\b", RegexOption.IGNORE_CASE) to "Grok",
        Regex("\\bmidjourney\\s*(?:basic|standard|pro)?\\b", RegexOption.IGNORE_CASE) to "Midjourney",
        Regex("\\bcanva\\s*(?:pro|edu|team)?\\b", RegexOption.IGNORE_CASE) to "Canva",
        Regex("\\bcapcut\\s*(?:pro)?\\b", RegexOption.IGNORE_CASE) to "CapCut",
        Regex("\\bnetflix\\s*(?:4k|uhd|premium|extra)?\\b", RegexOption.IGNORE_CASE) to "Netflix",
        Regex("\\byoutube\\s*(?:premium|music)?\\b", RegexOption.IGNORE_CASE) to "YouTube Premium",
        Regex("\\bspotify\\s*(?:premium)?\\b", RegexOption.IGNORE_CASE) to "Spotify",
        Regex("\\badobe\\s*(?:cc|creative cloud|all apps|photoshop)?\\b", RegexOption.IGNORE_CASE) to "Adobe",
        Regex("\\bopenai\\s*api\\b", RegexOption.IGNORE_CASE) to "OpenAI API",
        Regex("\\banthropic\\s*api\\b", RegexOption.IGNORE_CASE) to "Anthropic API",
        Regex("\\bopenrouter\\b", RegexOption.IGNORE_CASE) to "OpenRouter API",
        Regex("\\belevenlabs\\b", RegexOption.IGNORE_CASE) to "ElevenLabs",
        Regex("\\bnotion\\s*(?:plus|ai)?\\b", RegexOption.IGNORE_CASE) to "Notion",
        Regex("\\bfigma\\s*(?:pro|edu)?\\b", RegexOption.IGNORE_CASE) to "Figma",
        Regex("\\bduolingo\\s*(?:super|max)?\\b", RegexOption.IGNORE_CASE) to "Duolingo",
        Regex("\\boffice\\s*365\\b|\\bmicrosoft\\s*365\\b", RegexOption.IGNORE_CASE) to "Microsoft 365",
        Regex("\\btelegram\\s*premium\\b", RegexOption.IGNORE_CASE) to "Telegram Premium",
        Regex("\\bdiscord\\s*nitro\\b", RegexOption.IGNORE_CASE) to "Discord Nitro",
        Regex("\\bvp[ns]\\b|\\bnordvpn\\b|\\bexpressvpn\\b|\\bsurfshark\\b", RegexOption.IGNORE_CASE) to "VPN",
    )

    private val durationRe = Regex(
        "\\b(\\d{1,2})\\s*(thang|th|m|mo|month|months|nam|y|yr|year|years|ngay|day|days)\\b|" +
            "\\b(vinh vien|lifetime|tron doi)\\b",
        RegexOption.IGNORE_CASE,
    )

    // Bat gia: USD/USDT ($5, 4.5$, 5 USD, 5 USDT), VND (120.000đ, 50k, 1tr2, 1.5tr, 250000 vnd)
    private val usdPrefixRe = Regex("\\$\\s*(\\d+(?:[.,]\\d{1,2})?)")
    private val usdSuffixRe = Regex("\\b(\\d+(?:[.,]\\d{1,2})?)\\s*(?:\\$|usd|usdt)\\b", RegexOption.IGNORE_CASE)
    private val vndTrShortRe = Regex("\\b(\\d+)\\s*tr\\s*(\\d{1,2})\\b", RegexOption.IGNORE_CASE)
    private val vndTrRe = Regex("\\b(\\d+(?:[.,]\\d{1,2})?)\\s*(?:tr|trieu)\\b", RegexOption.IGNORE_CASE)
    private val vndKRe = Regex("\\b(\\d+(?:[.,]\\d{1,2})?)\\s*k\\b", RegexOption.IGNORE_CASE)
    private val vndFullRe = Regex("\\b(\\d{1,3}(?:[.,]\\d{3})+)\\s*(?:d|dong|vnd)?\\b", RegexOption.IGNORE_CASE)
    private val vndPlainRe = Regex("\\b(\\d{4,8})\\s*(?:d|dong|vnd)\\b", RegexOption.IGNORE_CASE)

    private val outOfStockRe = Regex("\\b(?:het hang|out of stock|sold out|tam het)\\b", RegexOption.IGNORE_CASE)
    private val inStockRe = Regex("\\b(?:con hang|in stock|restock|san hang|co hang|con \\d+)\\b", RegexOption.IGNORE_CASE)

    fun isTelegram(pkg: String): Boolean = pkg in telegramPkgs

    fun extractUsername(text: String): String? {
        val m = usernameRe.find(text) ?: return null
        val u = m.groupValues[1].ifBlank { m.groupValues[2] }.trim()
        return u.takeIf { it.length >= 4 }
    }

    fun looksLikeShop(pkg: String, title: String, body: String): Boolean {
        if (!isTelegram(pkg)) return false
        val fTitle = Folding.fold(title)
        val fBody = Folding.fold(body)
        val hasPrice = parsePrice(fBody) != null
        if (!hasPrice) return false
        return shopTitleCueRe.containsMatchIn(fTitle) || shopBodyCueRe.containsMatchIn(fBody)
    }

    fun parseOffers(body: String, convTitle: String = ""): List<ParsedShopOffer> {
        val globalUser = extractUsername(body) ?: extractUsername(convTitle)
        val lines = body.lines().map { it.trim() }.filter { it.length >= 4 }
        val results = mutableListOf<ParsedShopOffer>()

        // Thu boc tung dong truoc (hop voi bot dang bang gia nhieu san pham)
        for (line in lines) {
            val offer = parseSingleLine(line, globalUser)
            if (offer != null) {
                results += offer
                if (results.size >= 10) break
            }
        }

        // Neu khong co dong rieng le nao du ca ten + gia (vd: ten o dong 1, gia o dong 2),
        // gop ca tin lai thanh 1 offer
        if (results.isEmpty()) {
            val single = parseSingleLine(lines.joinToString(" · "), globalUser)
            if (single != null) results += single
        }

        return results.distinctBy { "${it.productKey}|${it.priceVnd}" }
    }

    private fun parseSingleLine(rawLine: String, fallbackUser: String?): ParsedShopOffer? {
        val folded = Folding.fold(rawLine)
        val price = parsePrice(folded) ?: return null
        // Loc gia qua vo ly (< 1.000d hoac > 500 trieu)
        if (price.first < 1_000L || price.first > 500_000_000L) return null

        val duration = parseDuration(folded)
        val stock = when {
            outOfStockRe.containsMatchIn(folded) -> "Hết hàng"
            inStockRe.containsMatchIn(folded) -> "Còn hàng"
            else -> ""
        }
        val username = extractUsername(rawLine) ?: fallbackUser

        // Tim ten san pham: uu tien khop danh sach SaaS/API quen thuoc, khong thi lay doan text sach truoc gia
        val knownMatch = knownProducts.firstNotNullOfOrNull { (re, _) ->
            re.find(rawLine)?.value?.trim()
        }
        val productName = (knownMatch ?: extractFallbackProductName(rawLine))
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(56)
        if (productName.length < 2) return null

        val keyBase = Folding.fold(productName)
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
        if (keyBase.isBlank()) return null

        val fullName = if (duration.isNotBlank() && !Folding.fold(productName).contains(Folding.fold(duration))) {
            "$productName ($duration)"
        } else {
            productName
        }

        return ParsedShopOffer(
            productName = fullName,
            productKey = keyBase,
            planDuration = duration,
            priceVnd = price.first,
            priceDisplay = price.second,
            stockStatus = stock,
            shopUsername = username,
            rawLine = rawLine.take(200),
        )
    }

    private fun extractFallbackProductName(rawLine: String): String {
        // Bo emoji/ky tu dau dong, lay phan truoc dau ":" / "-" / "|" / gia tien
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

    private fun parseDuration(folded: String): String {
        val m = durationRe.find(folded) ?: return ""
        if (m.groupValues[3].isNotBlank()) return "Vĩnh viễn"
        val n = m.groupValues[1]
        val u = m.groupValues[2].lowercase()
        return when {
            u.startsWith("th") || u == "m" || u.startsWith("mo") -> "$n tháng"
            u.startsWith("n") && u != "ngay" || u.startsWith("y") -> "$n năm"
            else -> "$n ngày"
        }
    }

    // Tra ve Pair(priceVnd, displayString)
    internal fun parsePrice(folded: String): Pair<Long, String>? {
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
