package com.inboxbrain.app.domain

import com.inboxbrain.app.core.Folding
import com.inboxbrain.app.data.db.ShopOffer
import com.inboxbrain.app.data.db.SourcedOffer
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt
import kotlin.math.roundToLong

object OfficialPrices {
    val zone = ZoneId.of("Asia/Taipei")
    val checked = LocalDate.of(2026, 12, 17).atStartOfDay(zone).toInstant().toEpochMilli()
    const val DAY = 86_400_000L
    data class Source(val url: String, val amount: Double, val pattern: Regex, val vnd: Boolean = false) {
        fun parse(text: String): Double? {
            val clean = text.replace(Regex("""[\s\u00a0]+"""), " ")
            val prices = pattern.findAll(clean).mapNotNull { it.groupValues[1].replace(",", "").toDoubleOrNull() }.distinct().toList()
            return prices.singleOrNull()?.takeIf { it in (amount * 0.4)..(amount * 2.5) }
        }
    }
    private const val maxPage = "https://support.claude.com/en/articles/11049762-choose-a-claude-plan"
    private const val proPage = "https://help.openai.com/en/articles/9793128-about-chatgpt-pro-tiers"
    val sources = mapOf(
        "ChatGPT Plus" to Source("https://help.openai.com/en/articles/6950777-what-is-chatgpt-plus", 20.0,
            Regex("""ChatGPT Plus is [^$]{1,180}\$([\d.]+)/month\b""")),
        "ChatGPT Go" to Source("https://openai.com/index/introducing-chatgpt-go/", 8.0,
            Regex("""ChatGPT Go at \$([\d.]+) USD/month""")),
        "Claude Pro" to Source("https://claude.com/pricing", 20.0,
            Regex("""\$(\d+(?:\.\d+)?) if billed monthly""")),
        "Claude Max 5x" to Source(maxPage, 100.0, Regex("""Max 5x\s+\$([\d.]+)\s+Monthly""")),
        "Claude Max 20x" to Source(maxPage, 200.0, Regex("""Max 20x\s+\$([\d.]+)\s+Monthly""")),
        "Spotify" to Source("https://www.spotify.com/vn-en/premium/", 65000.0,
            Regex("""Premium Individual for [^,]{0,18},.{0,40}then ₫([\d,]+)/month"""), true)
    ) + listOf(100, 200, 500).associate { tier ->
        "ChatGPT Pro $tier" to Source(proPage, tier.toDouble(), Regex("""Pro $tier\s+\$([\d.]+)\s"""))
    }

    data class Quote(val amount: Double, val at: Long)
    data class Match(val offer: ShopOffer, val original: Long, val at: Long, val url: String) {
        val delta = original - offer.price_vnd
        val saving = (delta * 100.0 / original).roundToInt()
        val roi = (delta * 100.0 / offer.price_vnd).roundToInt()
    }

    private val incompatible = Regex("""\b(?:share|shared|chung|ghep|slot|family|nhom|team|business|edu|student|trial|dung thu|used|da su dung|api|k12|duo|combo|[2-9]\d*\s*(?:acc|tai khoan|tk))\b""")
    fun match(o: ShopOffer, now: Long, rates: Map<String, Quote>): Match? {
        if (!ShopRanking.available(o) || ShopRanking.term(o) != ShopRanking.MONTH || o.unit_qty > 1.0) return null
        val raw = Folding.fold(o.raw_line)
        if (incompatible.containsMatchIn(raw)) return null
        val name = o.product_name.removeSuffix(" · Cá nhân")
        if (name == "Spotify" && !Regex("""\b(?:individual|ca nhan)\b""").containsMatchIn(raw)) return null
        val source = sources[name] ?: return null
        val q = rates[name] ?: Quote(source.amount, checked)
        if (now - q.at !in 0..30 * DAY || q.amount <= 0 || !q.amount.isFinite()) return null
        val price = (q.amount * if (source.vnd) 1L else ShopPriceParser.USD_TO_VND).roundToLong()
        return Match(o, price, q.at, source.url)
    }

    fun deals(rows: List<SourcedOffer>, now: Long, rates: Map<String, Quote>): List<Match> =
        ShopRanking.groups(rows.filter { it.offer.ts <= now }, now - 7 * DAY).values.flatten()
            .mapNotNull { match(it, now, rates) }.filter { it.delta > 0 }
            .groupBy { it.offer.product_name.removeSuffix(" · Cá nhân") }
            .values.flatMap { group -> group.filter { it.offer.price_vnd == group.minOf { m -> m.offer.price_vnd } } }
            .sortedByDescending { it.saving }
}
