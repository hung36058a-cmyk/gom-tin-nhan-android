package com.inboxbrain.app.llm

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.inboxbrain.app.core.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object ModelStore {
    const val HF_MODEL_URL = "https://huggingface.co/litert-community/Gemma3-1B-IT"
    private const val MODEL_FILE_NAME = "gemma3-1b-it-int4.task"
    private const val MIN_VALID_BYTES = 10L * 1024L * 1024L // >= 10 MB

    fun modelFile(ctx: Context): File {
        val dir = File(ctx.filesDir, "models")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, MODEL_FILE_NAME)
    }

    fun activeModelPath(ctx: Context): String? {
        val saved = Prefs.modelPath(ctx)
        if (saved.isNotBlank()) {
            val f = File(saved)
            if (f.exists() && f.length() >= MIN_VALID_BYTES) return f.absolutePath
        }
        val defaultFile = modelFile(ctx)
        if (defaultFile.exists() && defaultFile.length() >= MIN_VALID_BYTES) {
            Prefs.setModelPath(ctx, defaultFile.absolutePath)
            return defaultFile.absolutePath
        }
        return null
    }

    fun activeModelSizeMb(ctx: Context): Long {
        val path = activeModelPath(ctx) ?: return 0L
        return File(path).length() / (1024L * 1024L)
    }

    // Copy file .task tu trinh chon file Android theo tung cuc 256KB (khong ngốn RAM)
    suspend fun importFromUri(
        ctx: Context,
        uri: Uri,
        onProgressMb: (Long) -> Unit,
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val dest = modelFile(ctx)
            val tmp = File(dest.parentFile, "$MODEL_FILE_NAME.part")
            val input = ctx.contentResolver.openInputStream(uri)
                ?: return@withContext Result.failure(IllegalStateException("Không đọc được file đã chọn."))
            var total = 0L
            var lastReportedMb = -1L
            val mainHandler = Handler(Looper.getMainLooper())
            input.use { ins ->
                tmp.outputStream().use { outs ->
                    val buf = ByteArray(256 * 1024)
                    while (true) {
                        val n = ins.read(buf)
                        if (n <= 0) break
                        outs.write(buf, 0, n)
                        total += n
                        val mb = total / (1024L * 1024L)
                        if (mb != lastReportedMb) {
                            lastReportedMb = mb
                            mainHandler.post { onProgressMb(mb) }
                        }
                    }
                }
            }
            if (total < MIN_VALID_BYTES) {
                tmp.delete()
                return@withContext Result.failure(
                    IllegalArgumentException("File quá nhỏ (${total / 1024} KB), chưa phải file model Gemma .task (~530MB).")
                )
            }
            if (dest.exists()) dest.delete()
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true)
                tmp.delete()
            }
            Prefs.setModelPath(ctx, dest.absolutePath)
            Result.success(dest.absolutePath)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun deleteModel(ctx: Context) {
        val path = Prefs.modelPath(ctx)
        if (path.isNotBlank()) {
            try { File(path).delete() } catch (_: Exception) {}
        }
        try { modelFile(ctx).delete() } catch (_: Exception) {}
        Prefs.setModelPath(ctx, "")
    }
}
