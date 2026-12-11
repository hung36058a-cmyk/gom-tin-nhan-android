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
    suspend fun draftReply(
        convTitle: String,
        recentMessages: List<Message>,
        replyStyle: Int,
        zhBeta: Boolean,
    ): LlmResult

    suspend fun summarizeConversation(
        convTitle: String,
        recentMessages: List<Message>,
    ): LlmResult

    suspend fun unload()
}

object PromptBuilder {
    fun toneLabel(replyStyle: Int): String = when (replyStyle) {
        0 -> "Mình / bạn"
        1 -> "Anh / chị"
        2 -> "Tiếng Anh"
        else -> "Mình / bạn"
    }

    fun buildReplyPrompt(
        convTitle: String,
        recentMessages: List<Message>,
        replyStyle: Int,
        zhBeta: Boolean,
    ): String {
        val toneInstr = when (replyStyle) {
            1 -> "Trả lời bằng tiếng Việt lịch sự, xưng em/mình và gọi anh/chị, ngắn gọn 1-2 câu."
            2 -> "Reply in natural, polite, concise English (1-2 sentences)."
            else -> "Trả lời bằng tiếng Việt tự nhiên, thân mật, xưng 'mình' và gọi 'bạn', ngắn gọn 1-2 câu."
        }
        val zhNote = if (zhBeta) {
            " Nếu tin nhắn cuối cùng là tiếng Trung, hãy trả lời ngắn gọn bằng tiếng Trung tự nhiên."
        } else {
            ""
        }
        val history = recentMessages.takeLast(6).joinToString("\n") { m ->
            val who = if (m.is_outgoing) "Tôi" else (m.sender?.takeIf { it.isNotBlank() } ?: convTitle)
            "$who: ${m.body.take(220)}"
        }
        return buildString {
            appendLine("Bạn là trợ lý soạn nháp tin nhắn cá nhân. Chỉ trả về đúng nội dung câu trả lời, không giải thích thêm.")
            appendLine("Yêu cầu giọng điệu: $toneInstr$zhNote")
            appendLine("Hội thoại với: $convTitle")
            appendLine("Tin nhắn gần đây:")
            appendLine(history)
            append("Câu trả lời nháp:")
        }
    }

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

// Bo soan nhap & tom tat nhe chay ngay khi chua tai model Gemma-3-1B (~530MB)
// hoac khi chay tren gia lap x86 khong ho tro thu vien ARM64.
object TemplateDraftEngine {
    const val LABEL = "Nháp nhanh (chưa nạp Gemma)"

    fun draftReply(
        recentMessages: List<Message>,
        replyStyle: Int,
    ): LlmResult {
        val lastIn = recentMessages.lastOrNull { !it.is_outgoing } ?: recentMessages.lastOrNull()
        val body = lastIn?.body.orEmpty()
        val rules = RuleExtractor.extract(body, isOutgoing = false, collapsed = false)
        val types = rules.map { it.type }.toSet()

        val text = when (replyStyle) {
            1 -> when {
                TaskType.MONEY in types -> "Dạ vâng, để em kiểm tra rồi chuyển khoản và báo lại anh/chị nhé."
                TaskType.DEADLINE in types -> "Dạ em đã nắm lịch ạ, em sẽ sắp xếp đúng giờ và báo lại anh/chị."
                TaskType.ADDRESS in types || TaskType.ORDER in types -> "Dạ em nhận được thông tin rồi ạ, cảm ơn anh/chị nhiều."
                else -> "Dạ vâng, em nhận được tin nhắn rồi ạ, để em xem kỹ rồi phản hồi anh/chị ngay nhé."
            }

            2 -> when {
                TaskType.MONEY in types -> "Got it, thanks! I'll check and send the payment shortly."
                TaskType.DEADLINE in types -> "Sounds good, I've noted the time and will follow up before then."
                TaskType.ADDRESS in types || TaskType.ORDER in types -> "Thanks for the update! Received all the details."
                else -> "Got your message, thanks! I'll get back to you shortly."
            }

            else -> when {
                TaskType.MONEY in types -> "Ok bạn, để mình kiểm tra rồi chuyển khoản xong mình báo bạn nhé!"
                TaskType.DEADLINE in types -> "Ok bạn, mình nắm lịch rồi, mình sẽ sắp xếp đúng giờ nhé!"
                TaskType.ADDRESS in types || TaskType.ORDER in types -> "Ok mình nhận được thông tin rồi nha, cảm ơn bạn!"
                else -> "Ok mình thấy tin rồi nha, để mình xem rồi nhắn lại bạn liền!"
            }
        }
        return LlmResult(text = text, engineLabel = LABEL, ok = true)
    }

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
