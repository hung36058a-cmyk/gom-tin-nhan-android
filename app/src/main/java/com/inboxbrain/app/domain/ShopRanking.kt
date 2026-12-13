package com.inboxbrain.app.domain

import com.inboxbrain.app.data.db.ShopOffer
import com.inboxbrain.app.data.db.SourcedOffer

object ShopRanking {
    // Telegram reports are snapshots, never live inventory queries.
    fun stockLabel(o: ShopOffer) = when (o.stock_status) {
        "Hết hàng" -> "Shop đã báo hết hàng"
        "Còn hàng" -> "Còn lúc báo giá · Hiện chưa rõ"
        else -> "Chưa rõ tồn kho"
    }

    fun seller(o: ShopOffer) = o.pkg + "|" + o.shop_name.lowercase().trim()

    const val MONTH = "1 tháng / 30 ngày"

    fun term(o: ShopOffer) = when (val t = o.plan_duration.substringBefore(" · ")) {
        "30 ngày", "1 tháng" -> MONTH
        "" -> "Chưa rõ kỳ hạn"
        else -> if (t.endsWith("$ credit")) "Chưa rõ kỳ hạn" else t
    }

    fun available(o: ShopOffer) = o.price_vnd > 0 && o.stock_status != "Hết hàng"

    private fun comparable(o: ShopOffer) = listOf(
        o.product_key, o.unit_label, term(o), o.plan_duration.substringAfter(" · ", ""),
        if (o.unit_label == "tháng") 1.0 else o.unit_qty
    )

    private val hasQuota = Regex("""\d(?:[kmbKMB]? (?:token|request|credit|image|video)|\$ credit)|không giới hạn""")
    fun lowest(rows: List<ShopOffer>): Long? {
        val eligible = rows.filter(::available)
        val first = eligible.firstOrNull() ?: return null
        if (eligible.map(::seller).distinct().size < 2 || eligible.map(::comparable).distinct().size != 1) return null
        if (term(first) == "Chưa rõ kỳ hạn" || first.product_name.startsWith("API khác")) return null
        if ("API" in first.product_name && !hasQuota.containsMatchIn(first.product_key)) return null
        return eligible.minOf { it.price_vnd }
    }

    private val apiWord = Regex("""(?i)\bapi\b""")
    private fun refreshApi(o: ShopOffer): ShopOffer {
        if ('|' in o.product_key || ("API" !in o.product_name && !apiWord.containsMatchIn(o.raw_line))) return o
        val q = ShopPriceParser.parseOffers(o.raw_line, o.product_name).singleOrNull()
        if (q != null && "API" in q.productName && o.price_vnd > 0L) {
            return o.copy(product_key = q.productKey, product_name = q.productName,
                plan_duration = q.planDuration.ifBlank { o.plan_duration },
                price_vnd = q.priceVnd, price_display = q.priceDisplay,
                unit_qty = q.unitQty, unit_label = q.unitLabel,
                unit_price_vnd = q.unitPriceVnd, unit_price_display = q.unitPriceDisplay)
        }
        val info = ApiPlan.details(o.raw_line, o.unit_qty.takeIf { o.unit_label == "1$ credit" })
        return if (info.isBlank()) o else o.copy(product_key = o.product_key + "|" + info)
    }

    private val education = Regex("""\b(?:k[- ]?12|edu|education|student|sinh vien|hoc sinh)\b""", RegexOption.IGNORE_CASE)

    // Also classify existing imported rows, so upgrading needs no database rewrite.
    private fun classify(row: SourcedOffer): SourcedOffer {
        val o = row.offer
        if (o.product_name == "ChatGPT Business") {
            val role = ShopPriceParser.teamRole(o.raw_line.lowercase())
            if (role.isNotBlank()) return row.copy(offer = o.copy(
                product_name = o.product_name + " · $role", product_key = o.product_key + " " + role.lowercase()
            ))
        }
        if (o.product_name.endsWith(" · Edu") || !education.containsMatchIn(o.raw_line)) return row
        return row.copy(offer = o.copy(product_name = o.product_name + " · Edu", product_key = o.product_key + " edu"))
    }

    fun groups(rows: List<SourcedOffer>, since: Long = 0L): Map<String, List<ShopOffer>> {
        val source = rows.filter { !it.source_message.startsWith("demo_") && it.offer.ts >= since }
            .map { classify(it.copy(offer = refreshApi(it.offer))) }
        val importedByTitle = source.filter { it.source_key.startsWith("export:") }
            .groupBy { it.offer.pkg to it.offer.shop_name.trim() }
            .mapValues { (_, items) -> items.map { it.offer.conv_id }.distinct() }
        return source.groupBy { "${it.offer.product_key}|${it.offer.unit_label}" }.mapValues { (_, items) ->
            items.sortedWith(compareByDescending<SourcedOffer> { it.offer.ts }.thenByDescending { it.offer.id })
                .distinctBy { row ->
                    val o = row.offer
                    val importedId = importedByTitle[o.pkg to o.shop_name.trim()]?.singleOrNull()
                    val id = if (!row.source_key.startsWith("export:")) importedId ?: o.conv_id else o.conv_id
                    id to comparable(o)
                }
                .map { it.offer }
                .sortedWith(compareBy<ShopOffer> { !available(it) }
                    .thenBy { term(it) != MONTH }
                    .thenBy { it.price_vnd }
                    .thenByDescending { it.ts })
        }
    }
}
