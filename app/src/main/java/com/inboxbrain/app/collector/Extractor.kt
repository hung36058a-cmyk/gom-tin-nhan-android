package com.inboxbrain.app.collector

import android.app.Notification
import android.app.Person
import android.service.notification.StatusBarNotification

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
    private val collapsedRe = Regex("\\d+\\s*(tin nhắn|messages?)", RegexOption.IGNORE_CASE)

    @Suppress("DEPRECATION")
    fun extract(selfPkg: String, sbn: StatusBarNotification): List<Extracted> {
        val pkg = sbn.packageName
        if (pkg == selfPkg || pkg.startsWith("com.android.")) return emptyList()
        if (sbn.isOngoing) return emptyList()
        val n = sbn.notification
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return emptyList()
        val ex = n.extras

        // 1) MessagingStyle: doc tung Message tu EXTRA_MESSAGES (public API,
        //    extractMessagingStyleFromNotification la @hide nen khong dung)
        val msgs = ex.getParcelableArray(Notification.EXTRA_MESSAGES)
            ?.mapNotNull { it as? Notification.MessagingStyle.Message }
            .orEmpty()
        if (msgs.isNotEmpty()) {
            val user = try {
                ex.getParcelable<Person>(Notification.EXTRA_MESSAGING_PERSON)
            } catch (_: Exception) { null }
            var convTitle = ex.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()
                ?: ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()
            if (convTitle.isNullOrBlank()) convTitle = msgs.first().senderPerson?.name?.toString()
            return msgs.map { m ->
                val sender = m.senderPerson?.name?.toString()
                Extracted(
                    pkg = pkg,
                    title = convTitle,
                    sender = sender,
                    body = m.text?.toString().orEmpty(),
                    ts = if (m.timestamp in 1..sbn.postTime) m.timestamp else sbn.postTime,
                    isOutgoing = m.senderPerson == null || (user != null && m.senderPerson == user),
                    collapsed = false,
                )
            }
        }

        // 2) InboxStyle nhieu dong (Gmail)
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val lines = ex.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
        if (!lines.isNullOrEmpty()) {
            return lines.filter { !it.isNullOrBlank() }.map {
                Extracted(pkg, title, title, it.toString(), sbn.postTime, false, false)
            }
        }

        // 3) TEXT/BIG_TEXT thong thuong (Zalo, LINE...)
        val body = ex.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            ?: ex.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        if (body.isBlank()) return emptyList()
        val collapsed = collapsedRe.containsMatchIn(body) ||
            collapsedRe.containsMatchIn(title.orEmpty())
        return listOf(Extracted(pkg, title, title, body, sbn.postTime, false, collapsed))
    }
}
