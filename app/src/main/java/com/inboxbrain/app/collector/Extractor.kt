package com.inboxbrain.app.collector

import android.app.Notification
import android.app.Person
import android.service.notification.StatusBarNotification
import com.inboxbrain.app.core.AppFilter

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

    @Suppress("DEPRECATION")
    fun extract(
        selfPkg: String,
        sbn: StatusBarNotification,
        knownSelfName: String = "",
    ): List<Extracted> {
        val pkg = sbn.packageName
        if (AppFilter.isSystemNoise(selfPkg, pkg)) return emptyList()
        if (sbn.isOngoing) return emptyList()
        val n = sbn.notification
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return emptyList()
        val ex = n.extras ?: return emptyList()

        // 1) MessagingStyle: doc tung Message tu EXTRA_MESSAGES
        val msgs = ex.getParcelableArray(Notification.EXTRA_MESSAGES)
            ?.mapNotNull { it as? Notification.MessagingStyle.Message }
            .orEmpty()
        if (msgs.isNotEmpty()) {
            val user = try {
                ex.getParcelable<Person>(Notification.EXTRA_MESSAGING_PERSON)
            } catch (_: Exception) { null }
            val rawConvTitle = ex.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()
                ?: ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()
                ?: msgs.first().senderPerson?.name?.toString()
            val normTitle = ThreadNormalizer.normalizeTitle(rawConvTitle, pkg)
            return msgs.mapNotNull { m ->
                val text = m.text?.toString()?.trim().orEmpty()
                if (text.isBlank()) return@mapNotNull null
                val sender = m.senderPerson?.name?.toString()?.trim()
                val byPerson = m.senderPerson == null || (user != null && m.senderPerson == user)
                val byName = knownSelfName.isNotBlank() &&
                    sender != null && sender.equals(knownSelfName, ignoreCase = true)
                Extracted(
                    pkg = pkg,
                    title = normTitle,
                    sender = sender,
                    body = text,
                    ts = if (m.timestamp in 1..sbn.postTime) m.timestamp else sbn.postTime,
                    isOutgoing = byPerson || byName,
                    collapsed = false,
                )
            }
        }

        // 2) InboxStyle nhieu dong (Gmail, mot so app mail/SMS)
        val rawTitle = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val normTitle = ThreadNormalizer.normalizeTitle(rawTitle, pkg)
        val lines = ex.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
        if (!lines.isNullOrEmpty()) {
            return lines.mapNotNull { line ->
                val text = line?.toString()?.trim().orEmpty()
                if (text.isBlank()) return@mapNotNull null
                val split = ThreadNormalizer.splitInlineSender(normTitle, normTitle, text)
                val isOut = knownSelfName.isNotBlank() &&
                    split.sender != null && split.sender.equals(knownSelfName, ignoreCase = true)
                Extracted(
                    pkg = pkg,
                    title = normTitle,
                    sender = split.sender,
                    body = split.body,
                    ts = sbn.postTime,
                    isOutgoing = isOut,
                    collapsed = collapsedRe.containsMatchIn(split.body),
                )
            }
        }

        // 3) TEXT/BIG_TEXT thong thuong (Zalo, LINE, SMS...)
        val rawBody = ex.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            ?: ex.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        if (rawBody.isBlank()) return emptyList()
        val split = ThreadNormalizer.splitInlineSender(normTitle, normTitle, rawBody)
        val collapsed = collapsedRe.containsMatchIn(split.body)
        val isOut = knownSelfName.isNotBlank() &&
            split.sender != null && split.sender.equals(knownSelfName, ignoreCase = true)
        return listOf(
            Extracted(
                pkg = pkg,
                title = normTitle,
                sender = split.sender,
                body = split.body,
                ts = sbn.postTime,
                isOutgoing = isOut,
                collapsed = collapsed,
            )
        )
    }
}
