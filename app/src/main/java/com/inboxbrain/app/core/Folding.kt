package com.inboxbrain.app.core

import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale

object Folding {
    private val diacritics = Regex("\\p{Mn}+")

    // unicode61 tokenizer không fold dấu tiếng Việt -> tự fold trước khi lưu/search
    fun fold(s: String): String =
        Normalizer.normalize(s.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(diacritics, "")
            .replace('đ', 'd')
            .replace('Đ', 'd')

    // "họp 3h" -> "hop* 3h*"
    fun toFtsQuery(raw: String): String =
        raw.split(Regex("\\s+")).mapNotNull { tok ->
            val t = fold(tok).filter { it.isLetterOrDigit() }
            if (t.isEmpty()) null else "$t*"
        }.joinToString(" ")

    fun sha256(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
