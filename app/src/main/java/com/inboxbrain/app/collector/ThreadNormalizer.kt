package com.inboxbrain.app.collector

import com.inboxbrain.app.core.Folding

// Chuan hoa tieu de hoi thoai & nguoi gui de tranh tinh trang cung 1 nguoi/nhom
// bi tach thanh nhieu dong khac nhau (vi du "Nhom A (3 tin nhan)" vs "Nhom A").
object ThreadNormalizer {
    private val bidiMarks = Regex("[\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069]")
    private val multiSpace = Regex("\\s+")
    // "(3 tin nhắn)", "(2 tin mới)", "(5 messages)", "(12 unread)" o cuoi tieu de
    private val trailingCountRe = Regex(
        "\\s*[(\\[](?:\\d+\\+?\\s*(?:tin\\s*nhắn(?:\\s*mới)?|tin\\s*mới|tin|messages?|msgs?|unread|mới))[)\\]]\\s*$",
        RegexOption.IGNORE_CASE,
    )
    // Dau "Ten nguoi: noi dung" trong tin nhom khi app dung BIG_TEXT (Zalo/LINE)
    private val inlineSenderRe = Regex("^([^:\\n]{1,36}):\\s+(.+)$", RegexOption.DOT_MATCHES_ALL)

    fun normalizeTitle(rawTitle: String?, fallbackPkg: String): String {
        if (rawTitle.isNullOrBlank()) return fallbackPkg
        val cleaned = rawTitle
            .replace(bidiMarks, "")
            .replace(trailingCountRe, "")
            .replace(multiSpace, " ")
            .trim()
        return cleaned.ifBlank { fallbackPkg }
    }

    fun threadKey(pkg: String, normalizedTitle: String): String {
        val folded = Folding.fold(normalizedTitle).replace(multiSpace, " ").trim()
        return Folding.sha256("$pkg|$folded")
    }

    // Neu body dang "Minh: Mai hop 9h nhe" va title != sender -> tach rieng sender + body sach
    data class SplitBody(val sender: String?, val body: String)

    fun splitInlineSender(title: String?, currentSender: String?, rawBody: String): SplitBody {
        val body = rawBody.replace(bidiMarks, "").trim()
        val m = inlineSenderRe.matchEntire(body) ?: return SplitBody(currentSender, body)
        val prefix = m.groupValues[1].trim()
        val rest = m.groupValues[2].trim()
        // Khong tach neu prefix la thoi gian (vd "14:30") hoac URL ("https") hoac tu khoa ("Luu y", "Tong")
        if (prefix.isEmpty() || rest.isEmpty()) return SplitBody(currentSender, body)
        if (prefix.all { it.isDigit() } || prefix.equals("http", true) || prefix.equals("https", true)) {
            return SplitBody(currentSender, body)
        }
        val foldedPrefix = Folding.fold(prefix)
        if (foldedPrefix in setOf("luu y", "chu y", "thong bao", "dia chi", "dc", "stk", "tong", "ma don", "han", "deadline")) {
            return SplitBody(currentSender, body)
        }
        // Chi tach khi currentSender dang trung title (fallback BIG_TEXT cua nhom)
        if (currentSender == null || currentSender == title) {
            return SplitBody(prefix, rest)
        }
        return SplitBody(currentSender, body)
    }
}
