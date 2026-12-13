package com.inboxbrain.app.work

import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.inboxbrain.app.core.Graph
import com.inboxbrain.app.core.Folding
import com.inboxbrain.app.data.db.Conversation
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
                                applicationVersion = "0.5.9"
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

    suspend fun refresh(sources: List<Conversation>): String {
        val targets = sources.filter { it.is_shop && it.app_pkg == ShopLinks.TELEGRAM &&
            it.thread_key.startsWith("export:") }.associateBy { it.thread_key }
        if (targets.isEmpty()) return "Chưa có bot đã nhập"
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
        for (id in ids) {
            val key = when {
                id > 0 -> "bot_chat:$id"
                id < -1000000000000L -> "public_channel:${-id - 1000000000000L}"
                else -> continue
            }
            val shop = targets["export:" + Folding.sha256(key)] ?: continue
            val chat = (call(TdApi.GetChat().apply { chatId = id }) as? TdApi.Chat) ?: continue
            if (id > 0) {
                val user = call(TdApi.GetUser().apply { userId = id }) as? TdApi.User
                if (user?.type !is TdApi.UserTypeBot) continue
            } else if ((chat.type as? TdApi.ChatTypeSupergroup)?.isChannel != true) continue
            val quotes = mutableListOf<HistoryQuote>()
            var cursor = 0L
            val seen = hashSetOf<Long>()
            for (i in 1..4) {
                val history = call(TdApi.GetChatHistory().apply {
                    chatId = id
                    fromMessageId = cursor
                    limit = 50
                    onlyLocal = false
                }) as? TdApi.Messages ?: break
                if (i == 1) checked++
                val messages = history.messages.filterNotNull().filter { seen.add(it.id) }
                if (messages.isEmpty()) break
                for (m in messages) {
                    if (m.isOutgoing || m.chatId != id) continue
                    val text = when (val c = m.content) {
                        is TdApi.MessageText -> c.text.text
                        is TdApi.MessagePhoto -> c.caption.text
                        is TdApi.MessageVideo -> c.caption.text
                        else -> continue
                    }
                    val buttons = (m.replyMarkup as? TdApi.ReplyMarkupInlineKeyboard)?.rows
                        ?.flatMap { row -> row.map { it.text } }.orEmpty()
                    val body = (listOf(text) + buttons).joinToString("\n")
                    for (o in ShopPriceParser.parseOffers(body, shop.title, knownOnly = true)) {
                        quotes.add(HistoryQuote(m.id, maxOf(m.date, m.editDate) * 1000L, o))
                    }
                }
                cursor = messages.last().id
                if (seen.size >= 50 || messages.last().date * 1000L < System.currentTimeMillis() - 172800000L) break
            }
            if (quotes.isNotEmpty()) added += Graph.repo.saveHistory(
                listOf(HistoryShop(key, shop.title, quotes)), onlyEnabled = true)
        }
        return "Telegram $checked/${targets.size} nguồn · $added giá mới"
    }
}
