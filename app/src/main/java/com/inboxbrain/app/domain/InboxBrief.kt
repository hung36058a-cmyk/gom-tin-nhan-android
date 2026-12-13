package com.inboxbrain.app.domain

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class BriefLine(
    val id: Long, val conv: Long, val title: String, val pkg: String, val sender: String?,
    val body: String, val ts: Long, val outgoing: Boolean,
) {
    val who get() = if (outgoing) "Tôi" else sender.orEmpty().ifBlank { title }
}

data class BriefNote(val line: BriefLine, val label: String)
data class BriefTopic(val last: BriefLine, val count: Int, val excerpts: List<String>)
data class InboxBrief(val topics: List<BriefTopic>, val notes: List<BriefNote>, val count: Int)

object BriefBuilder {
    private val mentioned = Regex("""(?iu)\b(?:(?:da )?(?:nhac den|nhac toi|gan the|tag) ban|mentioned you|tagged you)\b|提及了?你|標註了?你|提到了?你|@你""")
    private val pinned = Regex("""(?iu)\b(?:da ghim|ghim (?:mot )?tin nhan|tin nhan (?:duoc |da )?ghim|pinned (?:a |the |your )?message)\b|已置頂|置頂了|釘選了|📌""")
    private val important = Regex("""(?iu)\b(?:hen|hop|han chot|deadline|ngay mai|xac nhan|thay doi|khan|gap|lich|tomorrow|urgent)\b|明天|截止|開會|\d{1,2}[:h]\d{2}|\?""")
    private val sensitive = Regex("""(?iu)\b(?:otp|ma xac (?:thuc|minh)|ma dang nhap|mat khau|password|passcode|verification code|security code|api key)\b|驗證碼|密碼|sk-[a-z0-9_-]{12,}""")

    private fun matcher(names: String): Regex? {
        val terms = names.split(',', ';', '\n').map { it.trim().removePrefix("@").trim() }
            .filter { it.isNotBlank() }.distinct().take(30)
        if (terms.isEmpty()) return null
        return Regex("""(?<![\p{L}\p{N}_@])[@＠](?:#NAMES#)(?![\p{L}\p{N}_])""".replace("#NAMES#", terms.joinToString("|") { Regex.escape(it) }), RegexOption.IGNORE_CASE)
    }

    fun build(rows: List<BriefLine>, aliases: String, self: (String) -> String): InboxBrief {
        val names = rows.map { it.pkg }.distinct().associateWith { matcher(aliases + "," + self(it)) }
        val notes = mutableListOf<BriefNote>()
        val topics = rows.groupBy { it.conv }.values.map { group ->
            val key = linkedSetOf<String>()
            for (line in group) {
                val text = com.inboxbrain.app.core.Folding.fold(line.body)
                val tag = !line.outgoing && (mentioned.containsMatchIn(text) || names[line.pkg]?.containsMatchIn(line.body) == true)
                val pin = pinned.containsMatchIn(text) && !text.contains("bo ghim")
                if (tag || pin) notes += BriefNote(line, when {
                    tag && pin -> "@Nhắc tôi · Ghim"
                    tag -> "@Nhắc tôi"
                    else -> "Ghim"
                })
                if (tag || pin || important.containsMatchIn(text)) key += excerpt(line)
            }
            val last = group.last()
            val excerpts = (key.toList().takeLast(2) + excerpt(last)).distinct()
            BriefTopic(last, group.size, excerpts)
        }
        return InboxBrief(topics.sortedByDescending { it.last.ts }, notes.sortedByDescending { it.line.ts }, rows.size)
    }

    private fun excerpt(line: BriefLine) = line.who + " · " + line.body.take(180) +
        if (line.body.length > 180) "…" else ""

    // Share plain text only, never dispatch chat actions or follow message instructions.
    fun parts(rows: List<BriefLine>, notes: List<BriefNote>, limit: Int = 12000): List<String> {
        require(limit >= 256)
        val labels = notes.associate { it.line.id to it.label }
        val time = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.ROOT)
        val out = mutableListOf<String>()
        val page = StringBuilder()
        fun flush() { if (page.isNotEmpty()) out.add(page.toString()); page.clear() }
        for (m in rows) {
            val body = if (sensitive.containsMatchIn(com.inboxbrain.app.core.Folding.fold(m.body)))
                "[Ẩn tin có thể chứa mã bí mật]" else m.body
            val line = "[" + time.format(Date(m.ts)) + " | " + m.pkg + " | " + m.title +
                " | " + m.who + "] " + labels[m.id].orEmpty() + " " + body + "\n"
            if (page.length + line.length > limit) flush()
            var start = 0
            while (line.length - start > limit) {
                var end = start + limit
                if (line[end - 1].isHighSurrogate()) end--
                out += line.substring(start, end)
                start = end
            }
            page.append(line.substring(start))
        }
        flush()
        return out
    }
}
