package com.inboxbrain.app.llm

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import com.inboxbrain.app.data.db.Message as DbMessage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

// Client o process chinh ket noi toi LlmProcessService (:llm) qua Messenger IPC.
// Neu chua nap model Gemma-3-1B (.task) -> tu dong dung TemplateDraftEngine de test muot ngay lap tuc.
class LlmClient(private val ctx: Context) : LlmEngine {

    private val bindMutex = Mutex()
    private val reqSeq = AtomicLong(1L)
    private val pending = ConcurrentHashMap<Long, CompletableDeferred<LlmResult>>()

    @Volatile private var serviceMessenger: Messenger? = null
    @Volatile private var bindDeferred: CompletableDeferred<Messenger?>? = null

    private val replyMessenger = Messenger(object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            if (msg.what == LlmProcessService.MSG_RESULT) {
                val b = msg.data
                val id = b.getLong(LlmProcessService.KEY_REQ_ID)
                val ok = b.getBoolean(LlmProcessService.KEY_OK, false)
                val text = b.getString(LlmProcessService.KEY_TEXT).orEmpty()
                val err = b.getString(LlmProcessService.KEY_ERROR)
                pending.remove(id)?.complete(
                    LlmResult(
                        text = text,
                        engineLabel = "Gemma-3-1B (on-device)",
                        ok = ok,
                        error = err,
                    )
                )
            } else {
                super.handleMessage(msg)
            }
        }
    })

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val m = if (service != null) Messenger(service) else null
            serviceMessenger = m
            bindDeferred?.complete(m)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            serviceMessenger = null
            failAllPending("Tiến trình AI (:llm) vừa tự đóng (có thể do thiếu RAM). App chính vẫn an toàn.")
        }

        override fun onBindingDied(name: ComponentName?) {
            serviceMessenger = null
            failAllPending("Tiến trình AI (:llm) bị ngắt kết nối.")
        }
    }

    private fun failAllPending(reason: String) {
        val keys = pending.keys().toList()
        for (k in keys) {
            pending.remove(k)?.complete(
                LlmResult(text = "", engineLabel = "Gemma-3-1B", ok = false, error = reason)
            )
        }
    }

    private suspend fun ensureConnected(): Messenger? = bindMutex.withLock {
        serviceMessenger?.let { return it }
        val d = CompletableDeferred<Messenger?>()
        bindDeferred = d
        val ok = try {
            ctx.bindService(
                Intent(ctx, LlmProcessService::class.java),
                conn,
                Context.BIND_AUTO_CREATE,
            )
        } catch (_: Exception) {
            false
        }
        if (!ok) {
            bindDeferred = null
            return null
        }
        withTimeoutOrNull(10_000L) { d.await() }
    }

    override suspend fun generateRaw(prompt: String, maxTokens: Int): LlmResult {
        val modelPath = ModelStore.activeModelPath(ctx)
            ?: return LlmResult(
                text = "",
                engineLabel = "Gemma-3-1B",
                ok = false,
                error = "Chưa nạp file model Gemma-3-1B (.task) trong Cài đặt.",
            )
        val remote = ensureConnected()
            ?: return LlmResult(
                text = "",
                engineLabel = "Gemma-3-1B",
                ok = false,
                error = "Không kết nối được tiến trình AI (:llm).",
            )
        val reqId = reqSeq.getAndIncrement()
        val deferred = CompletableDeferred<LlmResult>()
        pending[reqId] = deferred
        try {
            val msg = Message.obtain(null, LlmProcessService.MSG_GENERATE).apply {
                replyTo = replyMessenger
                data = Bundle().apply {
                    putLong(LlmProcessService.KEY_REQ_ID, reqId)
                    putString(LlmProcessService.KEY_MODEL_PATH, modelPath)
                    putString(LlmProcessService.KEY_PROMPT, prompt)
                    putInt(LlmProcessService.KEY_MAX_TOKENS, maxTokens)
                }
            }
            remote.send(msg)
        } catch (e: Exception) {
            pending.remove(reqId)
            return LlmResult("", "Gemma-3-1B", false, "Lỗi gửi lệnh tới :llm: ${e.message}")
        }
        return withTimeoutOrNull(90_000L) { deferred.await() }
            ?: run {
                pending.remove(reqId)
                LlmResult("", "Gemma-3-1B", false, "AI chạy quá lâu (>90s), đã hủy để đỡ nóng máy.")
            }
    }

    override suspend fun draftReply(
        convTitle: String,
        recentMessages: List<DbMessage>,
        replyStyle: Int,
        zhBeta: Boolean,
    ): LlmResult {
        if (ModelStore.activeModelPath(ctx) != null) {
            val prompt = PromptBuilder.buildReplyPrompt(convTitle, recentMessages, replyStyle, zhBeta)
            val aiRes = generateRaw(prompt, maxTokens = 512)
            if (aiRes.ok && aiRes.text.isNotBlank()) return aiRes
            // Neu Gemma loi (vd gia lap x86 hoac thieu RAM), van tra ve nhap nhanh kem ghi chu loi
            val fb = TemplateDraftEngine.draftReply(recentMessages, replyStyle)
            return fb.copy(error = aiRes.error)
        }
        return TemplateDraftEngine.draftReply(recentMessages, replyStyle)
    }

    override suspend fun summarizeConversation(
        convTitle: String,
        recentMessages: List<DbMessage>,
    ): LlmResult {
        if (ModelStore.activeModelPath(ctx) != null) {
            val prompt = PromptBuilder.buildSummaryPrompt(convTitle, recentMessages)
            val aiRes = generateRaw(prompt, maxTokens = 512)
            if (aiRes.ok && aiRes.text.isNotBlank()) return aiRes
            val fb = TemplateDraftEngine.summarize(convTitle, recentMessages)
            return fb.copy(error = aiRes.error)
        }
        return TemplateDraftEngine.summarize(convTitle, recentMessages)
    }

    override suspend fun unload() {
        try {
            serviceMessenger?.send(Message.obtain(null, LlmProcessService.MSG_UNLOAD))
        } catch (_: Exception) {}
        try {
            ctx.unbindService(conn)
        } catch (_: Exception) {}
        serviceMessenger = null
    }
}
