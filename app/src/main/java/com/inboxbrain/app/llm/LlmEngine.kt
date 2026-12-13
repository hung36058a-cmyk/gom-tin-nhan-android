package com.inboxbrain.app.llm

import com.inboxbrain.app.data.db.Message
import com.inboxbrain.app.domain.RuleExtractor
import com.inboxbrain.app.domain.TaskType

data class LlmResult(
    val text: String,
    val engineLabel: String,
    val ok: Boolean,
    val error: String? = null,
)

interface LlmEngine {
    suspend fun generateRaw(prompt: String, maxTokens: Int = 512): LlmResult
    suspend fun summarizeConversation(
        convTitle: String,
        recentMessages: List<Message>,
    ): LlmResult

    suspend fun unload()
}

object PromptBuilder {
    fun buildSummaryPrompt(
        convTitle: String,
        recentMessages: List<Message>,
    ): String {
        val history = recentMessages.takeLast(12).joinToString("\n") { m ->
            val who = if (m.is_outgoing) "Tôi" else (m.sender?.takeIf { it.isNotBlank() } ?: convTitle)
            "$who: ${m.body.take(220)}"
        }
        return buildString {
            appendLine("Tóm tắt cuộc hội thoại sau bằng tiếng Việt trong tối đa 3 gạch đầu dòng ngắn gọn (ý chính, việc cần làm, hạn chót/số tiền nếu có).")
            appendLine("Hội thoại: $convTitle")
            appendLine(history)
            append("Tóm tắt:")
        }
    }
}

object LocalSummary {
    const val LABEL = "Tóm tắt nhanh"
    fun summarize(convTitle: String, recentMessages: List<Message>): LlmResult {
        if (recentMessages.isEmpty()) {
            return LlmResult("Chưa có tin nhắn nào để tóm tắt.", LABEL, ok = true)
        }
        val incoming = recentMessages.filter { !it.is_outgoing }
        val rules = incoming.flatMap { RuleExtractor.extract(it.body, false, it.collapsed) }
            .distinctBy { "${it.type}|${it.highlight}" }
        val lines = mutableListOf<String>()
        lines += "• Hội thoại \"$convTitle\" có ${recentMessages.size} tin gần đây (${incoming.size} tin đến)."
        if (rules.isNotEmpty()) {
            rules.take(3).forEach { r ->
                lines += "• ${TaskType.badge(r.type)} ${TaskType.label(r.type)}: ${r.highlight}"
            }
        } else {
            val last = recentMessages.last().body.take(120)
            lines += "• Tin mới nhất: \"$last\""
        }
        lines += "(Nạp file Gemma-3-1B trong Cài đặt để bật tóm tắt bằng AI thật.)"
        return LlmResult(text = lines.joinToString("\n"), engineLabel = LABEL, ok = true)
    }
}
