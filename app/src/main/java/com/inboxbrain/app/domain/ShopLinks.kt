package com.inboxbrain.app.domain

import java.net.URI

object ShopLinks {
    const val ZALO = "com.zing.zalo"
    const val TELEGRAM = "org.telegram.messenger"
    const val WEB = "shop.web"
    private val urls = Regex("""(?i)\bhttps?://[^\s<>"|]+""")
    private val buy = Regex("""(?i)(?:mua(?: ngay| hàng)?|đặt mua|sản phẩm|link mua|order|buy(?: now)?|product)\s*[:：→\-]?\s*$""")
    private val domain = Regex("""(?:[a-z0-9-]+\.)+[a-z]{2,}""")
    fun source(pkg: String) = when (pkg) {
        ZALO -> "Zalo"
        WEB -> "Web"
        else -> "Telegram"
    }

    fun https(input: String): String? {
        val value = input.trim()
        if (value.length !in 10..2048 || '\\' in value) return null
        val uri = runCatching { URI(value) }.getOrNull() ?: return null
        val host = uri.host?.lowercase() ?: return null
        if (uri.scheme != "https" || uri.userInfo != null || uri.port !in setOf(-1, 443) ||
            !domain.matches(host) || host.endsWith(".local") || host.endsWith(".localhost")) return null
        if (host in setOf("zalo.me", "t.me", "telegram.me") && uri.path.orEmpty().trim('/').isEmpty()) return null
        return uri.toASCIIString()
    }

    fun normalize(input: String, pkg: String): String? {
        val s = input.trim()
        if (s.startsWith("zalo.me/") || s.startsWith("t.me/")) return https("https://$s")
        https(s)?.let { return it }
        if (pkg == ZALO && Regex("""0[35789]\d{8}""").matches(s)) return "https://zalo.me/$s"
        return if (ShopPriceParser.isTelegram(pkg)) TelegramShopLink.username(s) else null
    }

    fun withoutUrls(text: String) = urls.replace(text, " ")
    fun host(url: String) = runCatching { URI(url).host }.getOrNull()?.lowercase()
    fun productUrl(body: String, line: String, single: Boolean): String? {
        val matches = body.lines().flatMap { row ->
            urls.findAll(row).mapNotNull { m ->
                val prefix = row.take(m.range.first).trim()
                val sameRow = prefix.isNotEmpty() && line.contains(prefix) && ShopPriceParser.hasProduct(prefix)
                if ((!single && !sameRow) || (!buy.containsMatchIn(prefix) && !sameRow)) return@mapNotNull null
                if (Regex("""(?i)\b(?:admin|support|hỗ trợ|liên hệ|contact)\s*:?\s*$""").containsMatchIn(prefix)) return@mapNotNull null
                https(m.value.trimEnd('.', ',', ')', ']', ';'))
            }.toList()
        }.distinct()
        return matches.singleOrNull()
    }
}
