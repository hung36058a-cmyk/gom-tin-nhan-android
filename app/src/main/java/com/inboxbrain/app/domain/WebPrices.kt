package com.inboxbrain.app.domain

import org.jsoup.Jsoup
import java.net.InetAddress
import java.net.URI
import javax.net.ssl.HttpsURLConnection

/** Explicit, user-supplied public page only. No scripts, redirects, cookies or messages. */
object WebPrices {
    private const val MAX_BYTES = 2_000_000
    private val money = Regex("""(?i)(?:\d[\d.,]*\s*(?:₫|đ|vnd|usdt?\b|k\b)|\$\s*\d[\d.,]*)""")
    private val action = Regex("""(?i)(?:^|/)(?:logout|login|checkout|cart|payment|order)(?:[/?#]|$)|add-to-cart""")

    fun read(input: String): HistoryShop? {
        val address = requireNotNull(ShopLinks.https(input))
        val uri = URI(address)
        require(!action.containsMatchIn(address))
        require(InetAddress.getAllByName(uri.host).all {
            !it.isLoopbackAddress && !it.isLinkLocalAddress && !it.isSiteLocalAddress &&
                !it.isAnyLocalAddress && !it.isMulticastAddress && (it.address[0].toInt() and 254) != 252
        })
        val conn = uri.toURL().openConnection() as HttpsURLConnection
        try {
            conn.connectTimeout = 7000
            conn.readTimeout = 9000
            conn.instanceFollowRedirects = false
            conn.useCaches = false
            conn.setRequestProperty("Accept", "text/html")
            require(conn.responseCode == 200 && conn.contentType.orEmpty().startsWith("text/html", true))
            require(conn.contentLengthLong <= MAX_BYTES)
            val bytes = conn.inputStream.use { stream ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val n = stream.read(buffer)
                    if (n <= 0) break
                    require(out.size() + n <= MAX_BYTES)
                    out.write(buffer, 0, n)
                }
                out.toByteArray()
            }
            val doc = Jsoup.parse(bytes.inputStream(), null, address)
            return parse(doc, address, System.currentTimeMillis())
        } finally {
            conn.disconnect()
        }
    }

    internal fun parse(doc: org.jsoup.nodes.Document, address: String, time: Long): HistoryShop? {
        val host = requireNotNull(ShopLinks.host(address))
        doc.select("script,style,del,s,strike,nav,footer,template,[hidden],.old-price,.price-old").remove()
        val cards = doc.select("article, tr, li, .product, .product-card, .product-item, [itemtype$=Product], a[href], main")
        val offers = cards.asSequence().mapNotNull { card ->
            val text = card.text().trim().replace("₫", "đ")
            if (text.length !in 4..480 || !ShopPriceParser.hasProduct(text) ||
                money.findAll(text).count() != 1) return@mapNotNull null
            val links = card.select("a[href]").mapNotNull link@{ a ->
                val href = ShopLinks.https(a.absUrl("href")) ?: return@link null
                href.takeIf { ShopLinks.host(it) == host && !action.containsMatchIn(it) }
            }.distinct()
            if (links.size > 1) return@mapNotNull null
            val quote = ShopPriceParser.parseOffers(text, knownOnly = true).singleOrNull() ?: return@mapNotNull null
            if (quote.priceVnd <= 0L) return@mapNotNull null
            quote.copy(saleUrl = links.firstOrNull() ?: address)
        }.distinctBy { listOf(it.productKey, it.planDuration, it.saleUrl, it.priceVnd) }.take(300).toList()
        if (offers.isEmpty()) return null
        return HistoryShop("web:$address", host, offers.mapIndexed { i, o -> HistoryQuote(time + i, time, o) },
            ShopLinks.WEB, address)
    }
}
