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

    fun menusEnabled() = Graph.app.getSharedPreferences("shop_options", 0).getBoolean("menus", false)
    fun setMenus(on: Boolean) {
        Graph.app.getSharedPreferences("shop_options", 0).edit().putBoolean("menus", on).apply()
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
                                applicationVersion = "0.5.16"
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
        setMenus(false)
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

    private fun body(m: TdApi.Message): String {
        val content = when (val c = m.content) {
            is TdApi.MessageText -> c.text.text
            is TdApi.MessagePhoto -> c.caption.text
            is TdApi.MessageVideo -> c.caption.text
            is TdApi.MessageDocument -> c.caption.text
            else -> return ""
        }
        val buttons = (m.replyMarkup as? TdApi.ReplyMarkupInlineKeyboard)?.rows
            ?.flatMap { row -> row.map { it.text } }.orEmpty()
        return (listOf(content) + buttons).joinToString("\n").trim()
    }

    private suspend fun record(m: TdApi.Message, title: String): Boolean {
        if (m.isOutgoing || m.date * 1000L < ShopSync.startTime()) return false
        val text = body(m)
        if (text.isBlank()) return false
        val timestamp = maxOf(m.date, m.editDate) * 1000L
        val item = Extracted(ShopLinks.TELEGRAM, title, title, text, timestamp, false, false)
        val hash = Folding.sha256("${item.pkg}|${Folding.fold(title)}|$text")
        return Graph.repo.ingest(item, "td:${m.chatId}:${m.id}", 0L, hash)
    }

    private suspend fun recent(id: Long, limitCount: Int): List<TdApi.Message> {
        val result = call(TdApi.GetChatHistory().apply {
            chatId = id
            limit = limitCount
        }) as? TdApi.Messages
        return result?.messages?.filterNotNull()?.filter { it.chatId == id && !it.isOutgoing }.orEmpty()
    }

    private suspend fun candidate(chat: TdApi.Chat): Boolean {
        val privateChat = chat.type as? TdApi.ChatTypePrivate ?: return false
        if (chat.lastMessage == null) return false
        val user = call(TdApi.GetUser().apply { userId = privateChat.userId }) as? TdApi.User ?: return false
        if (user.type !is TdApi.UserTypeBot) return false
        val last = vault.getLong("menu-${chat.id}", 0L)
        if (System.currentTimeMillis() - last < 6_000_000L) return false
        return MenuRules.isShop(chat.title, listOf(body(chat.lastMessage))) ||
            MenuRules.isShop(chat.title, recent(chat.id, 16).map(::body))
    }

    private fun permitted() = menusEnabled() && ShopSync.enabled() &&
        Prefs.isAppEnabled(Graph.app, ShopLinks.TELEGRAM) && stage.value == "ready" &&
        System.currentTimeMillis() >= vault.getLong("menu_pause", 0L)

    private suspend fun browse(id: Long, title: String): Int {
        if (!permitted() || Graph.repo.blockedTelegram(title)) return 0
        val recent = recent(id, 5)
        val old = recent.associate { it.id to body(it) }.toMutableMap()
        val started = System.currentTimeMillis()
        if (!vault.edit().putLong("menu-$id", started).commit()) return 0
        var saved = 0
        suspend fun request(f: TdApi.Function<*>): Boolean {
            if (!permitted() || Graph.repo.blockedTelegram(title)) return false
            val response = call(f) ?: return false
            if (response is TdApi.Error && response.code == 429) {
                vault.edit().putLong("menu_pause", System.currentTimeMillis() + 86_400_000L).apply()
            }
            return response !is TdApi.Error
        }
        if (!request(TdApi.SendMessage().apply {
            chatId = id
            options = TdApi.MessageSendOptions().apply { disableNotification = true }
            inputMessageContent = TdApi.InputMessageText().apply {
                text = TdApi.FormattedText().apply { text = "/menu" }
            }
        })) return 0
        val visited = mutableSetOf<String>()
        for (step in 0..10) {
            var page: TdApi.Message? = null
            for (attempt in 1..3) {
                delay(1250L)
                if (!permitted()) return saved
                val incoming = recent(id, 6).filter {
                    maxOf(it.date, it.editDate) * 1000L >= started - 1000 && old[it.id] != body(it)
                }
                if (incoming.isEmpty()) continue
                for (m in incoming) {
                    old[m.id] = body(m)
                    if (record(m, title)) saved++
                }
                page = incoming.firstOrNull { it.replyMarkup is TdApi.ReplyMarkupInlineKeyboard }
                if (page != null) break
            }
            val current = page ?: break
            if (step == 10) break
            val keyboard = current.replyMarkup as? TdApi.ReplyMarkupInlineKeyboard ?: break
            val choices = keyboard.rows.flatMap { row -> row.mapNotNull { button ->
                val data = (button.type as? TdApi.InlineKeyboardButtonTypeCallback)?.data ?: return@mapNotNull null
                val code = data.toString(Charsets.UTF_8)
                if (!MenuRules.allows(button.text, code) || code in visited) return@mapNotNull null
                code to data
            } }
            val choice = choices.minByOrNull { if (it.first in listOf("back", "home", "menu")) 1 else 0 } ?: break
            visited.add(choice.first)
            if (!request(TdApi.GetCallbackQueryAnswer().apply {
                chatId = id
                messageId = current.id
                payload = TdApi.CallbackQueryPayloadData().apply { data = choice.second }
            })) break
        }
        return saved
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
        val shops = mutableListOf<Pair<Long, String>>()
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
            val title = ThreadNormalizer.normalizeTitle(chat.title, ShopLinks.TELEGRAM)
            if (Graph.repo.blockedTelegram(title)) continue
            if (permitted() && candidate(chat)) shops.add(id to title)
            if (chat.lastMessage?.let { maxOf(it.date, it.editDate) * 1000L < since } == true) continue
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
                    if (record(m, title)) added++
                }
                cursor = messages.last().id
                if (messages.last().date * 1000L < since) break
                if (page == 12) partial = true
            }
        }
        if (!partial && ids.isNotEmpty()) vault.edit().putLong("last_scan", now).apply()
        var menus = 0
        val completed = withTimeoutOrNull(210_000L) {
            for ((id, title) in shops.sortedBy { vault.getLong("menu-${it.first}", 0L) }) {
                if (!permitted()) break
                added += browse(id, title)
                menus++
            }
            true
        }
        if (completed == null || menus < shops.size) partial = true
        return "Telegram · $menus/${shops.size} menu · $checked cuộc trò chuyện · $added tin bán mới" +
            if (partial || ids.size >= 400) " · Có thể chưa đủ" else ""
    }
}
