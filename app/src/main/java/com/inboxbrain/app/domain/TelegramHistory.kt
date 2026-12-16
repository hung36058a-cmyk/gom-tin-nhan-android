package com.inboxbrain.app.domain

import com.google.gson.Strictness
import com.inboxbrain.app.core.Folding
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.Reader
import java.time.LocalDateTime
import java.time.ZoneId

data class HistoryQuote(val messageId: Long, val time: Long, val offer: ParsedShopOffer)
data class HistoryShop(val key: String, val title: String, val quotes: List<HistoryQuote>,
    val pkg: String = ShopLinks.TELEGRAM, val destination: String = "")
data class HistoryScan(val chats: Int, val messages: Int, val shops: List<HistoryShop>)

/** Only route to an explicitly bound handle or a peer from a Telegram export.
 * A mention inside a price message can point to support, an advertiser, or another shop. */
object TelegramShopLink {
    private val handle = Regex("""(?i)(?:@|(?:https?://)?t\.me/)?([a-z][a-z0-9_]{3,31})/?""")
    fun username(input: String) = handle.matchEntire(input.trim())?.groupValues?.get(1)
        ?.takeUnless { it.lowercase() in setOf("joinchat", "share", "proxy", "login", "resolve", "addstickers") }

    fun fromExport(key: String): String? {
        val id = key.substringAfter(':', "").toLongOrNull()?.takeIf { it > 0 } ?: return null
        return when (key.substringBefore(':')) {
            "bot_chat" -> "user_id:$id"
            "public_channel", "private_channel", "private_supergroup", "public_supergroup" -> "chat_id:$id"
            else -> null
        }
    }

    fun uri(target: String): String? {
        username(target)?.let { return "tg://resolve?domain=$it" }
        val (kind, id) = Regex("""(user_id|chat_id):([1-9][0-9]{0,18})""")
            .matchEntire(target)?.destructured ?: return null
        if (id.toLongOrNull() == null) return null
        return "tg://openmessage?$kind=$id"
    }
}

/** One pass over Telegram Desktop's result.json. Keep only the newest priced lines, never entire chats. */
object TelegramHistory {
    private val money = Regex("""[$₫]|\d\s*(?:k\b|tr|vnd|usd|đ|d\b|[.,]\d{3})""", RegexOption.IGNORE_CASE)

    fun pasted(title: String, body: String, time: Long, link: String = ""): HistoryShop? {
        val name = title.trim()
        if (name.isEmpty() || body.isBlank()) return null
        val target = link.trim().ifEmpty { name.takeIf { it.startsWith("@") }.orEmpty() }
        val pkg = when {
            target.startsWith("zalo.me/") || ShopLinks.host(target) == "zalo.me" -> ShopLinks.ZALO
            target.startsWith("https://") && ShopLinks.host(target) !in setOf("t.me", "telegram.me") -> ShopLinks.WEB
            else -> ShopLinks.TELEGRAM
        }
        val destination = if (target.isBlank()) "" else ShopLinks.normalize(target, pkg) ?: return null
        val offers = SaleFilter.classify(pkg, name, body)?.offers.orEmpty()
        if (offers.isEmpty()) return null
        return HistoryShop("paste:${name.lowercase()}:$destination", name, offers.map { HistoryQuote(time, time, it) }, pkg, destination)
    }

    fun scan(source: Reader, progress: (Int) -> Unit = {}): HistoryScan {
        val shops = mutableListOf<HistoryShop>()
        var count = 0
        var chats = 0
        var ownId = ""
        var recognized = false
        val reader = JsonReader(source).apply { strictness = Strictness.STRICT }

        fun readChat(root: Boolean) {
            var id = ""
            var title = ""
            var type = ""
            var hasMessages = false
            var shopUrl = ""
            val newest = linkedMapOf<Triple<String, String, String>, HistoryQuote>()
            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "id" -> id = reader.scalar()
                    "name" -> title = reader.scalar()
                    "shop_url" -> shopUrl = reader.scalar()
                    "type" -> type = reader.scalar()
                    "personal_information" -> {
                        reader.beginObject()
                        while (reader.hasNext()) {
                            if (reader.nextName() == "user_id") ownId = "user" + reader.scalar()
                            else reader.skipValue()
                        }
                        reader.endObject()
                    }
                    "chats", "left_chats" -> {
                        require(root)
                        reader.beginObject()
                        while (reader.hasNext()) {
                            if (reader.nextName() != "list") {
                                reader.skipValue()
                                continue
                            }
                            recognized = true
                            reader.beginArray()
                            while (reader.hasNext()) readChat(false)
                            reader.endArray()
                        }
                        reader.endObject()
                    }
                    "messages" -> {
                        recognized = true
                        hasMessages = true
                        reader.beginArray()
                        while (reader.hasNext()) {
                            val m = reader.message()
                            if (++count % 250 == 0) progress(count)
                            if (m == null || m.from == ownId && ownId.isNotEmpty()) continue
                            if ((type == "personal_chat" || type == "bot_chat") && id.isNotEmpty() &&
                                m.from.startsWith("user") && m.from != "user$id") continue
                            if (!money.containsMatchIn(m.body) && !ShopPriceParser.reportsSoldOut(Folding.fold(m.body))) continue
                            val offers = SaleFilter.classify(ShopLinks.TELEGRAM, title, m.body)?.offers.orEmpty()
                            for (offer in offers) {
                                val key = Triple(offer.productKey, offer.unitLabel, offer.planDuration)
                                val old = newest[key]
                                if (old == null || m.time > old.time ||
                                    (m.time == old.time && m.id >= old.messageId)) {
                                    newest[key] = HistoryQuote(m.id, m.time, offer)
                                }
                            }
                        }
                        reader.endArray()
                    }
                    else -> reader.skipValue()
                }
            }
            reader.endObject()
            if (!hasMessages) return
            chats++
            if (newest.isEmpty()) return
            val name = title.ifBlank { "Telegram $id" }
            val zalo = type == "zalo_group"
            val contact = if (zalo) ShopLinks.https(shopUrl).orEmpty() else ""
            shops += HistoryShop("$type:${id.ifBlank { name }}", name, newest.values.toList(),
                if (zalo) ShopLinks.ZALO else ShopLinks.TELEGRAM, contact)
        }

        readChat(true)
        require(recognized && reader.peek() == JsonToken.END_DOCUMENT)
        return HistoryScan(chats, count, shops.sortedByDescending { it.quotes.size })
    }

    private data class Row(val id: Long, val time: Long, val from: String, val body: String)

    private fun JsonReader.message(): Row? {
        var id = 0L
        var time = 0L
        var edited = 0L
        var date = ""
        var kind = ""
        var from = ""
        var text = ""
        var entities = ""
        var buttons = ""
        beginObject()
        while (hasNext()) {
            when (nextName()) {
                "id" -> id = scalar().toLongOrNull() ?: 0L
                "type" -> kind = scalar()
                "date_unixtime" -> time = scalar().toLongOrNull() ?: 0L
                "edited_unixtime" -> edited = scalar().toLongOrNull() ?: 0L
                "date" -> date = scalar()
                "from_id" -> from = scalar()
                "text" -> text = richText()
                "text_entities" -> if (text.isEmpty()) entities = richText() else skipValue()
                "inline_bot_buttons" -> buttons = richText("\n")
                else -> skipValue()
            }
        }
        endObject()
        if (kind != "message" || id <= 0L) return null
        val body = text.ifBlank { entities } + if (buttons.isBlank()) "" else "\n$buttons"
        if (body.isBlank()) return null
        val ts = if (time > 0L) time else runCatching {
            LocalDateTime.parse(date).atZone(ZoneId.systemDefault()).toEpochSecond()
        }.getOrNull() ?: return null
        if (ts !in 1..253402300799L) return null
        return Row(id, (if (edited in ts..253402300799L) edited else ts) * 1000, from, body)
    }

    // Telegram text is either a string or a sequence of strings and formatted fragments.
    // Button callback data and hidden links are never executed or stored.
    private fun JsonReader.richText(separator: String = "", depth: Int = 0): String {
        require(depth < 8)
        return when (peek()) {
            JsonToken.BEGIN_ARRAY -> {
                beginArray()
                val parts = StringBuilder()
                while (hasNext()) {
                    if (parts.isNotEmpty()) parts.append(separator)
                    parts.append(richText(separator, depth + 1))
                }
                endArray()
                parts.toString()
            }
            JsonToken.BEGIN_OBJECT -> {
                beginObject()
                var value = ""
                var type = ""
                while (hasNext()) {
                    when (nextName()) {
                        "text" -> value = scalar()
                        "type" -> type = scalar()
                        else -> skipValue()
                    }
                }
                endObject()
                if (type == "strikethrough") "" else value
            }
            else -> scalar()
        }
    }

    private fun JsonReader.scalar(): String = when (peek()) {
        JsonToken.STRING, JsonToken.NUMBER -> nextString()
        else -> { skipValue(); "" }
    }
}
