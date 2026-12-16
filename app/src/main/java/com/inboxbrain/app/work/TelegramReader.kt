package com.inboxbrain.app.work

import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.inboxbrain.app.core.Graph
import com.inboxbrain.app.core.Folding
import com.inboxbrain.app.collector.Extracted
import com.inboxbrain.app.collector.ThreadNormalizer
import com.inboxbrain.app.core.Prefs
import com.inboxbrain.app.domain.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.io.File
import java.security.SecureRandom
import android.util.Base64

object TelegramReader {
    val stage = MutableStateFlow("off")
    val error = MutableStateFlow("")
    @Volatile private var client: Client? = null
    private val vault by lazy {
        val key = MasterKey.Builder(Graph.app).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(Graph.app, "tg_private", key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
    }

    private fun fail() { error.value = "Telegram chưa kết nối được. Kiểm tra thông tin và thử lại." }

    private fun send(f: TdApi.Function<*>) {
        client?.send(f) { if (it is TdApi.Error) {
            error.value = when (it.code) {
                429 -> "Quá nhiều lần thử. Hãy đợi rồi thử lại."
                else -> "Telegram từ chối yêu cầu. Kiểm tra thông tin đăng nhập."
            }
        } }
    }

    @Synchronized private fun start() {
        if (client != null) return
        val id = vault.getInt("id", 0)
        if (id <= 0) return
        val hash = vault.getString("hash", null) ?: return
        val key = Base64.decode(vault.getString("key", ""), Base64.NO_WRAP)
        val dir = File(Graph.app.noBackupFilesDir, "tg-prices").apply { mkdirs() }
        stage.value = "wait"
        try {
            System.loadLibrary("tdjni")
            Client.execute(TdApi.SetLogVerbosityLevel(0))
            client = Client.create({ obj ->
                if (obj is TdApi.UpdateAuthorizationState) {
                    when (obj.authorizationState) {
                        is TdApi.AuthorizationStateWaitTdlibParameters -> synchronized(this) {
                            send(TdApi.SetTdlibParameters().apply {
                                databaseDirectory = dir.absolutePath
                                filesDirectory = dir.absolutePath
                                databaseEncryptionKey = key
                                useMessageDatabase = false
                                useChatInfoDatabase = true
                                useSecretChats = false
                                apiId = id
                                apiHash = hash
                                systemLanguageCode = "vi"
                                deviceModel = "Android"
                                systemVersion = android.os.Build.VERSION.RELEASE
                                applicationVersion = "0.5.15"
                            })
                        }
                        is TdApi.AuthorizationStateWaitPhoneNumber -> stage.value = "phone"
                        is TdApi.AuthorizationStateWaitCode -> stage.value = "code"
                        is TdApi.AuthorizationStateWaitPassword -> stage.value = "password"
                        is TdApi.AuthorizationStateReady -> stage.value = "ready"
                        is TdApi.AuthorizationStateClosed -> { client = null; stage.value = "off" }
                        is TdApi.AuthorizationStateClosing, is TdApi.AuthorizationStateLoggingOut -> stage.value = "wait"
                        else -> stage.value = "unsupported"
                    }
                }
            }, { fail() }, { fail() })
        } catch (_: LinkageError) { stage.value = "off"; fail() }
    }

    fun submit(id: String, value: String) {
        val before = stage.value
        error.value = ""
        Graph.scope.launch {
            try {
                when (before) {
                    "off" -> {
                        val api = id.trim().toIntOrNull() ?: 0
                        require(api > 0 && Regex("[a-fA-F0-9]{32}").matches(value.trim()))
                        val key = vault.getString("key", null) ?: Base64.encodeToString(
                            ByteArray(32).apply { SecureRandom().nextBytes(this) }, Base64.NO_WRAP)
                        vault.edit().putInt("id", api).putString("hash", value.trim()).putString("key", key).commit()
                        start()
                    }
                    "phone" -> send(TdApi.SetAuthenticationPhoneNumber().apply { phoneNumber = value.trim() })
                    "code" -> send(TdApi.CheckAuthenticationCode().apply { code = value.trim() })
                    "password" -> send(TdApi.CheckAuthenticationPassword().apply { password = value })
                }
            } catch (_: Exception) { fail() }
        }
    }

    fun restore() { Graph.scope.launch { try { start() } catch (_: Exception) { fail() } } }
    fun logout() {
        Graph.scope.launch {
            vault.edit().remove("id").remove("hash").commit()
            send(TdApi.LogOut())
        }
    }

    private suspend fun call(f: TdApi.Function<*>): TdApi.Object? {
        val result = CompletableDeferred<TdApi.Object>()
        client?.send(f) { result.complete(it) } ?: return null
        return withTimeoutOrNull(12000L) { result.await() }
    }

    suspend fun refresh(): String {
        start()
        if (stage.value == "off") return "Chưa kết nối API Telegram"
        if (withTimeoutOrNull(15000L) { stage.first { it == "ready" } } == null)
            return "Cần kiểm tra đăng nhập Telegram"
        val ids = mutableSetOf<Long>()
        for (list in listOf(TdApi.ChatListMain(), TdApi.ChatListArchive())) {
            for (i in 1..4) {
                val result = call(TdApi.LoadChats().apply { chatList = list; limit = 100 })
                if (result !is TdApi.Ok) break
            }
            val chats = call(TdApi.GetChats().apply { chatList = list; limit = 400 }) as? TdApi.Chats
            chats?.chatIds?.let { ids.addAll(it.toList()) }
        }
        var checked = 0
        var added = 0
        val now = System.currentTimeMillis()
        val since = vault.getLong("last_scan", ShopSync.startTime())
            .coerceIn(now - 172_800_000L, now - 6_000_000L) - 60_000L
        var partial = false
        for (id in ids) {
            currentCoroutineContext().ensureActive()
            if (!Prefs.isAppEnabled(Graph.app, ShopLinks.TELEGRAM)) return "Đã tắt Telegram"
            val chat = call(TdApi.GetChat().apply { chatId = id }) as? TdApi.Chat
            if (chat == null) { partial = true; continue }
            if (chat.type is TdApi.ChatTypeSecret || chat.title.isBlank()) continue
            if (chat.lastMessage?.let { maxOf(it.date, it.editDate) * 1000L < since } == true) continue
            val title = ThreadNormalizer.normalizeTitle(chat.title, ShopLinks.TELEGRAM)
            if (Graph.repo.blockedTelegram(title)) continue
            var cursor = 0L
            val seen = hashSetOf<Long>()
            for (page in 1..12) {
                val history = call(TdApi.GetChatHistory().apply {
                    chatId = id
                    fromMessageId = cursor
                    limit = 50
                    onlyLocal = false
                }) as? TdApi.Messages
                if (history == null) { partial = true; break }
                if (page == 1) checked++
                val messages = history.messages.filterNotNull().filter { seen.add(it.id) }
                if (messages.isEmpty()) break
                for (m in messages) {
                    val timestamp = maxOf(m.date, m.editDate) * 1000L
                    if (m.isOutgoing || m.chatId != id || m.date * 1000L < ShopSync.startTime() || timestamp < since) continue
                    val text = when (val c = m.content) {
                        is TdApi.MessageText -> c.text.text
                        is TdApi.MessagePhoto -> c.caption.text
                        is TdApi.MessageVideo -> c.caption.text
                        is TdApi.MessageDocument -> c.caption.text
                        else -> continue
                    }
                    val buttons = (m.replyMarkup as? TdApi.ReplyMarkupInlineKeyboard)?.rows
                        ?.flatMap { row -> row.map { it.text } }.orEmpty()
                    val body = (listOf(text) + buttons).joinToString("\n").trim()
                    val item = Extracted(ShopLinks.TELEGRAM, title, title, body, timestamp, false, false)
                    val hash = Folding.sha256("${item.pkg}|${Folding.fold(title)}|$body")
                    if (Graph.repo.ingest(item, "td:$id:${m.id}", 0L, hash)) added++
                }
                cursor = messages.last().id
                if (messages.last().date * 1000L < since) break
                if (page == 12) partial = true
            }
        }
        if (!partial && ids.isNotEmpty()) vault.edit().putLong("last_scan", now).apply()
        return "Telegram · $checked cuộc trò chuyện · $added tin bán mới" +
            if (partial || ids.size >= 400) " · Có thể chưa đủ" else ""
    }
}
