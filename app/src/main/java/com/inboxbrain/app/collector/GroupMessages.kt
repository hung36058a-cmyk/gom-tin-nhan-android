package com.inboxbrain.app.collector

/** Interpret only text actually supplied by Android. A hidden preview is one notice. */
internal object GroupMessages {
    private val count = Regex(
        """^(?:(?:bạn có|you have)\s+)?(?:\d+\+?\s*)?(?:tin nhắn(?: mới)?|tin mới|(?:new )?messages?|則新訊息|条新消息)(?:\s+(?:từ|from)\s+.+)?[.!…]?$""",
        RegexOption.IGNORE_CASE
    )
    private val senderInGroup = Regex("""^(.{1,64}?) (?:trong nhóm|trong|in|@) (.+)$""", RegexOption.IGNORE_CASE)

    fun isCount(value: String) = count.matches(value.trim())

    fun fromLine(
        pkg: String, title: String, line: String, summary: Boolean, ts: Long, self: String
    ): Extracted? {
        val raw = line.trim()
        if (raw.isEmpty()) return null
        val split = Extractor.splitBody(pkg == "com.zing.zalo", title, raw)
        val prefix = split.sender.orEmpty()
        val explicit = prefix != title && split.body != raw
        val generic = title == pkg || title.equals("Zalo", true) || title.equals("Messenger", true) ||
            title.equals("Messenger Lite", true) || isCount(title)
        val namedGroup = if (summary && explicit) senderInGroup.matchEntire(prefix) else null
        val name = when {
            namedGroup != null -> namedGroup.groupValues[2]
            summary && generic && explicit -> prefix
            generic -> com.inboxbrain.app.core.AppFilter.friendlyName(pkg) ?: pkg
            else -> title
        }
        val detail = if (summary && generic && explicit && namedGroup == null)
            Extractor.splitBody(pkg == "com.zing.zalo", name, split.body) else split
        val sender = namedGroup?.groupValues?.get(1) ?: detail.sender
        return Extracted(pkg, ThreadNormalizer.normalizeTitle(name, pkg), sender, detail.body, ts,
            self.isNotBlank() && sender.equals(self, true), isCount(detail.body))
    }

    // Remove one matching summary row per visible child, keeping uncovered groups.
    fun uncovered(rows: List<Extracted>, children: List<Extracted>): List<Extracted> {
        if (children.isEmpty()) return rows
        val remaining = children.toMutableList()
        return rows.filter { row ->
            if (row.collapsed && row.title == com.inboxbrain.app.core.AppFilter.friendlyName(row.pkg))
                return@filter false
            val index = remaining.indexOfFirst { child ->
                child.pkg == row.pkg && child.body == row.body &&
                    (row.title == child.title || row.title == child.sender && row.sender == child.sender) &&
                    (row.sender == child.sender || row.sender == row.title || child.sender == child.title)
            }
            if (index >= 0) remaining.removeAt(index)
            index == -1
        }
    }

    // InboxStyle re-posts previous lines with a new postTime. Match occurrences, not just distinct bodies.
    fun fresh(rows: List<Extracted>, previous: List<Extracted>): List<Extracted> {
        val remaining = previous.toMutableList()
        return rows.filter { row ->
            val index = remaining.indexOfFirst { it.title == row.title && it.sender == row.sender &&
                it.body == row.body && it.isOutgoing == row.isOutgoing }
            if (index >= 0) remaining.removeAt(index)
            index == -1
        }
    }
}
