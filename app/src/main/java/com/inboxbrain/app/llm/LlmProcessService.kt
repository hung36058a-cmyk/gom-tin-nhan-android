package com.inboxbrain.app.llm

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession
import java.io.File
import java.util.concurrent.Executors

// Chay trong process :llm rieng biet!
// Neu model Gemma-3-1B thieu RAM hoac loi thu vien native, chi process :llm tat —
// app chinh va dich vu gom thong bao van song 100%.
class LlmProcessService : Service() {

    companion object {
        const val MSG_GENERATE = 1
        const val MSG_UNLOAD = 2
        const val MSG_RESULT = 10

        const val KEY_REQ_ID = "req_id"
        const val KEY_MODEL_PATH = "model_path"
        const val KEY_PROMPT = "prompt"
        const val KEY_MAX_TOKENS = "max_tokens"
        const val KEY_OK = "ok"
        const val KEY_TEXT = "text"
        const val KEY_ERROR = "error"
    }

    private val worker = Executors.newSingleThreadExecutor()
    private var llm: LlmInference? = null
    private var loadedPath: String = ""

    private val incomingHandler = object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            when (msg.what) {
                MSG_GENERATE -> {
                    val data = msg.data
                    val reqId = data.getLong(KEY_REQ_ID)
                    val modelPath = data.getString(KEY_MODEL_PATH).orEmpty()
                    val prompt = data.getString(KEY_PROMPT).orEmpty()
                    val maxTokens = data.getInt(KEY_MAX_TOKENS, 512).coerceIn(128, 1024)
                    val replyTo = msg.replyTo
                    worker.execute {
                        handleGenerate(reqId, modelPath, prompt, maxTokens, replyTo)
                    }
                }

                MSG_UNLOAD -> {
                    worker.execute { closeEngine() }
                }

                else -> super.handleMessage(msg)
            }
        }
    }

    private val messenger = Messenger(incomingHandler)

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    override fun onDestroy() {
        worker.execute { closeEngine() }
        worker.shutdown()
        super.onDestroy()
    }

    private fun handleGenerate(
        reqId: Long,
        modelPath: String,
        prompt: String,
        maxTokens: Int,
        replyTo: Messenger?,
    ) {
        val out = Bundle().apply { putLong(KEY_REQ_ID, reqId) }
        try {
            val file = File(modelPath)
            if (!file.exists()) {
                throw IllegalStateException("Không tìm thấy file model tại: $modelPath")
            }
            val engine = ensureLoaded(modelPath, maxTokens)
            val sessionOpts = LlmInferenceSession.LlmInferenceSessionOptions.builder()
                .setTemperature(0.4f)
                .setTopK(40)
                .build()
            val session = LlmInferenceSession.createFromOptions(engine, sessionOpts)
            val text = try {
                session.addQueryChunk(prompt)
                session.generateResponse()?.trim().orEmpty()
            } finally {
                try { session.close() } catch (_: Throwable) {}
            }
            out.putBoolean(KEY_OK, text.isNotBlank())
            out.putString(KEY_TEXT, text)
            if (text.isBlank()) {
                out.putString(KEY_ERROR, "Model trả về kết quả rỗng.")
            }
        } catch (t: Throwable) {
            val msg = when (t) {
                is UnsatisfiedLinkError ->
                    "Thiết bị/giả lập này không hỗ trợ thư viện AI ARM64 của MediaPipe (chạy tốt trên điện thoại thật như S20 FE)."
                is OutOfMemoryError ->
                    "Máy đang thiếu RAM để nạp Gemma-3-1B. Thử đóng bớt app nền rồi chạy lại."
                else -> t.message ?: t.javaClass.simpleName
            }
            out.putBoolean(KEY_OK, false)
            out.putString(KEY_ERROR, msg)
        }

        try {
            val reply = Message.obtain(null, MSG_RESULT).apply { data = out }
            replyTo?.send(reply)
        } catch (_: Exception) {}
    }

    private fun ensureLoaded(modelPath: String, maxTokens: Int): LlmInference {
        val cur = llm
        if (cur != null && loadedPath == modelPath) return cur
        closeEngine()
        val opts = LlmInference.LlmInferenceOptions.builder()
            .setModelPath(modelPath)
            .setMaxTokens(maxTokens.coerceAtLeast(512))
            .build()
        val created = LlmInference.createFromOptions(applicationContext, opts)
        llm = created
        loadedPath = modelPath
        return created
    }

    private fun closeEngine() {
        try { llm?.close() } catch (_: Throwable) {}
        llm = null
        loadedPath = ""
    }
}
