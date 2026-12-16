package com.inboxbrain.app.collector

import android.app.Notification
import android.app.Person
import android.service.notification.StatusBarNotification
import com.inboxbrain.app.core.AppFilter
import com.inboxbrain.app.domain.ShopPriceParser

data class Extracted(
    val pkg: String,
    val title: String?,
    val sender: String?,
    val body: String,
    val ts: Long,
    val isOutgoing: Boolean,
    val collapsed: Boolean,
)

object Extractor {
    private val collapsedRe = Regex("^\\s*\\d+\\s*(tin nhắn|tin mới|messages?)\\b", RegexOption.IGNORE_CASE)

    // A price label like "Claude Pro: 150k" is part of the message, not the sender.
    internal fun splitBody(telegram: Boolean, title: String, body: String): ThreadNormalizer.SplitBody {
        val prefix = body.substringBefore(':', "").take(50)
        if (telegram && (ShopPriceParser.hasProduct(prefix) ||
                ShopPriceParser.isPlanLabel(prefix) ||
                com.inboxbrain.app.domain.SaleFilter.priceAtStart(body.substringAfter(':', "")))) return ThreadNormalizer.SplitBody(title, body.trim())
        return ThreadNormalizer.splitInlineSender(title, title, body)
    }

    // Telegram may include a priced button as an action on the latest message.
    // Only read its visible title. Never trigger PendingIntents or reuse it for older rows.
    internal fun attachPriceActions(rows: List<Extracted>, labels: List<String>): List<Extracted> {
        val last = rows.lastOrNull() ?: return rows
        if (last.collapsed || last.isOutgoing || !ShopPriceParser.isTelegram(last.pkg)) return rows
        val prices = labels.map { it.trim() }.filter {
            ShopPriceParser.isPriceButton(it) && it !in last.body
        }.distinct()
        if (prices.isEmpty()) return rows
        return rows.dropLast(1) + last.copy(body = (listOf(last.body) + prices).joinToString("\n"))
    }

    @Suppress("DEPRECATION")
    fun extract(
        selfPkg: String,
        sbn: StatusBarNotification,
        knownSelfName: String = "",
    ): List<Extracted> {
        val pkg = sbn.packageName
        if (AppFilter.isSystemNoise(selfPkg, pkg)) return emptyList()
        val chat = MessageFilter.isGroupChatApp(pkg)
        val n = sbn.notification
        val ex = n.extras ?: return emptyList()

        val hasMessages = !ex.getParcelableArray(Notification.EXTRA_MESSAGES).isNullOrEmpty()
        if (sbn.isOngoing && !(chat && (hasMessages || n.category == Notification.CATEGORY_MESSAGE))) return emptyList()
        if (!MessageFilter.accept(
                pkg, n.category, ex.getString(Notification.EXTRA_TEMPLATE), n.channelId,
                ex.containsKey(Notification.EXTRA_MEDIA_SESSION),
                hasMessages,
                n.actions?.any { a -> a.remoteInputs?.any { it.allowFreeFormInput } == true } == true,
            )
        ) return emptyList()

        val isGroupSummary = (n.flags and Notification.FLAG_GROUP_SUMMARY) != 0
        val isTele = ShopPriceParser.isTelegram(pkg)
        val isShopSource = ShopPriceParser.isShopSource(pkg)
        val conversation = ex.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()
            ?.takeIf { it.isNotBlank() }
        val heading = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.takeIf { it.isNotBlank() }
            ?: ex.getCharSequence(Notification.EXTRA_TITLE_BIG)?.toString()
        val actionableSummary = chat || isShopSource || hasMessages || n.category == Notification.CATEGORY_MESSAGE
        if (isGroupSummary && !actionableSummary) return emptyList()

        fun withPrices(rows: List<Extracted>) =
            if (isTele && !isGroupSummary) attachPriceActions(rows,
                n.actions?.mapNotNull { it.title?.toString() }.orEmpty()) else rows

        // 1) MessagingStyle: dung API chinh chu getMessagesFromBundleArray (API 28+)
        //    Truoc day ep kieu truc tiep as? MessagingStyle.Message luon tra rong vi Android dong goi Bundle[]!
        val rawMsgBundles = ex.getParcelableArray(Notification.EXTRA_MESSAGES)
        val msgs = if (!rawMsgBundles.isNullOrEmpty()) {
            try {
                Notification.MessagingStyle.Message.getMessagesFromBundleArray(rawMsgBundles)
            } catch (_: Throwable) {
                emptyList()
            }
        } else {
            emptyList()
        }

        if (msgs.isNotEmpty()) {
            val user = try {
                ex.getParcelable<Person>(Notification.EXTRA_MESSAGING_PERSON)
            } catch (_: Exception) { null }
            val rawConvTitle = conversation ?: heading
                ?: msgs.first().senderPerson?.name?.toString()
            val normTitle = ThreadNormalizer.normalizeTitle(rawConvTitle, pkg)
            val extracted = msgs.mapNotNull { m ->
                val text = m.text?.toString()?.trim().orEmpty().ifBlank {
                    if (chat && m.dataUri != null) "📎 Tệp đính kèm" else ""
                }
                if (text.isBlank()) return@mapNotNull null
                val sender = m.senderPerson?.name?.toString()?.trim()
                val byPerson = m.senderPerson == null || (user != null && m.senderPerson == user)
                val byName = knownSelfName.isNotBlank() &&
                    sender != null && sender.equals(knownSelfName, ignoreCase = true)
                Extracted(
                    pkg = pkg,
                    title = if (chat && isGroupSummary && conversation == null &&
                        (heading == null || heading.equals(AppFilter.friendlyName(pkg), true) || GroupMessages.isCount(heading))
                    ) sender ?: normTitle else normTitle,
                    sender = sender,
                    body = text,
                    ts = if (m.timestamp in 1..sbn.postTime) m.timestamp else sbn.postTime,
                    isOutgoing = byPerson || byName,
                    collapsed = false,
                )
            }
            if (extracted.isNotEmpty()) return withPrices(extracted)
        }

        // 2) InboxStyle nhieu dong (Gmail, Telegram gom nhieu bot/chat)
        val rawTitle = conversation ?: heading
        val normTitle = ThreadNormalizer.normalizeTitle(rawTitle, pkg)
        val lines = ex.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
        if (!lines.isNullOrEmpty()) {
            val out = lines.mapNotNull { line ->
                val text = line?.toString()?.trim().orEmpty()
                if (text.isBlank()) return@mapNotNull null
                if (chat) return@mapNotNull GroupMessages.fromLine(pkg, normTitle, text,
                    isGroupSummary, sbn.postTime, knownSelfName)
                val split = splitBody(isShopSource, normTitle, text)
                // Neu la Telegram summary ("Shop A: Spotify 35k"), dung ten Shop lam title hoi thoai rieng!
                val lineTitle = if (isGroupSummary && actionableSummary && !split.sender.isNullOrBlank() && split.sender != normTitle) {
                    ThreadNormalizer.normalizeTitle(split.sender, pkg)
                } else if (isGroupSummary) {
                    return@mapNotNull null
                } else {
                    normTitle
                }
                val isOut = knownSelfName.isNotBlank() &&
                    split.sender != null && split.sender.equals(knownSelfName, ignoreCase = true)
                Extracted(
                    pkg = pkg,
                    title = lineTitle,
                    sender = split.sender,
                    body = split.body,
                    ts = sbn.postTime,
                    isOutgoing = isOut,
                    collapsed = collapsedRe.containsMatchIn(split.body),
                )
            }
            if (out.isNotEmpty()) return withPrices(out)
        }

        // 3) TEXT/BIG_TEXT thong thuong (Zalo, LINE, SMS, Telegram don...)
        if (isGroupSummary && !chat) return emptyList()
        val rawBody = ex.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.takeIf { it.isNotBlank() }
            ?: ex.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        if (chat) {
            val body = rawBody.ifBlank { heading?.takeIf(GroupMessages::isCount).orEmpty() }
            if (body.isBlank()) return emptyList()
            val parts = if (isGroupSummary && body.lines().all { ": " in it }) body.lines() else listOf(body)
            return parts.mapNotNull {
                GroupMessages.fromLine(pkg, normTitle, it, isGroupSummary, sbn.postTime, knownSelfName)
            }
        }
        if (rawBody.isBlank()) return emptyList()
        val split = splitBody(isShopSource, normTitle, rawBody)
        val collapsed = collapsedRe.containsMatchIn(split.body)
        val isOut = knownSelfName.isNotBlank() &&
            split.sender != null && split.sender.equals(knownSelfName, ignoreCase = true)
        return withPrices(listOf(
            Extracted(
                pkg = pkg,
                title = normTitle,
                sender = split.sender,
                body = split.body,
                ts = sbn.postTime,
                isOutgoing = isOut,
                collapsed = collapsed,
            )
        ))
    }
}
