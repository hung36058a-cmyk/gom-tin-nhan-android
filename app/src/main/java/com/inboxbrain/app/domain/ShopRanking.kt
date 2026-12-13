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
            .map { classify(it) }
        val importedByTitle = source.filter { it.source_key.startsWith("export:") }
            .groupBy { it.offer.pkg to it.offer.shop_name.trim() }
            .mapValues { (_, items) -> items.map { it.offer.conv_id }.distinct() }
        return source.groupBy { "${it.offer.product_key}|${it.offer.unit_label}" }.mapValues { (_, items) ->
            items.sortedWith(compareByDescending<SourcedOffer> { it.offer.ts }.thenByDescending { it.offer.id })
                .distinctBy { row ->
                    val o = row.offer
                    val importedId = importedByTitle[o.pkg to o.shop_name.trim()]?.singleOrNull()
                    val id = if (!row.source_key.startsWith("export:")) importedId ?: o.conv_id else o.conv_id
                    id to o.plan_duration
                }
                .map { it.offer }
                .sortedWith(compareBy<ShopOffer> { it.stock_status == "Hết hàng" }
                    .thenBy { if (it.unit_price_vnd > 0L) it.unit_price_vnd else it.price_vnd }
                    .thenBy { it.price_vnd }
                    .thenByDescending { it.ts })
        }
    }
}
