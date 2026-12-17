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
                                applicationVersion = "0.5.17"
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
        val buttons = when (val keyboard = m.replyMarkup) {
            is TdApi.ReplyMarkupInlineKeyboard -> keyboard.rows.flatMap { row -> row.map { it.text } }
            is TdApi.ReplyMarkupShowKeyboard -> keyboard.rows.flatMap { row -> row.map { it.text } }
            else -> emptyList()
        }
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
        val latest = chat.lastMessage ?: return false
        val user = call(TdApi.GetUser().apply { userId = privateChat.userId }) as? TdApi.User ?: return false
        if (user.type !is TdApi.UserTypeBot) return false
        val last = vault.getLong("menu-${chat.id}", 0L)
        // One upgrade pass may follow a menu already requested by 0.5.16.
        if (System.currentTimeMillis() - last < 6_000_000L && vault.contains("rotation-${chat.id}")) return false
        return MenuRules.isShop(chat.title, listOf(body(latest))) ||
            MenuRules.isShop(chat.title, recent(chat.id, 16).map(::body))
    }

    private fun permitted() = menusEnabled() && ShopSync.enabled() &&
        Prefs.isAppEnabled(Graph.app, ShopLinks.TELEGRAM) && stage.value == "ready" &&
        System.currentTimeMillis() >= vault.getLong("menu_pause", 0L)

    private fun keys(m: TdApi.Message): List<MenuKey> = when (val k = m.replyMarkup) {
        is TdApi.ReplyMarkupInlineKeyboard -> k.rows.flatMap { row -> row.mapNotNull { b ->
            val data = (b.type as? TdApi.InlineKeyboardButtonTypeCallback)?.data ?: return@mapNotNull null
            MenuKey(m.id, b.text, data.toString(Charsets.UTF_8))
        } }
        is TdApi.ReplyMarkupShowKeyboard -> k.rows.flatMap { row -> row.mapNotNull { b ->
            if (b.type is TdApi.KeyboardButtonTypeText) MenuKey(m.id, b.text) else null
        } }
        else -> emptyList()
    }

    private fun signature(m: TdApi.Message) = body(m) to keys(m)

    private suspend fun message(id: Long, mid: Long) =
        (call(TdApi.GetMessage().apply { chatId = id; messageId = mid }) as? TdApi.Message)
            ?.takeIf { it.chatId == id && !it.isOutgoing }

    private class MenuStats {
        var attempted = 0
        var replied = 0
        var opened = 0
        var saved = 0
        var offers = 0
        var withPrice = 0
        var incomplete = 0
    }

    private suspend fun browse(id: Long, title: String, stats: MenuStats) {
        if (!permitted() || Graph.repo.blockedTelegram(title)) return
        val history = recent(id, 12)
        val old = history.associate { it.id to signature(it) }.toMutableMap()
        val started = System.currentTimeMillis()
        val previous = vault.getLong("menu-$id", 0L)
        val reuse = started - previous < 6_000_000L
        val offset = vault.getInt("rotation-$id", 0)
        if (reuse && vault.contains("rotation-$id")) return
        if (!vault.edit().putLong("menu-$id", if (reuse) previous else started)
                .putInt("rotation-$id", offset + 1).commit()) return
        stats.attempted++
        val seen = mutableSetOf<String>()
        val distinctPrices = mutableSetOf<Triple<String, String, Long>>()
        suspend fun save(text: String, mid: Long, context: String, stamp: Long) {
            val clean = MenuQuotes.extract(text, context) ?: return
            val sale = SaleFilter.classify(ShopLinks.TELEGRAM, title, clean) ?: return
            if (sale.offers.isEmpty() || !seen.add(clean)) return
            val item = Extracted(ShopLinks.TELEGRAM, title, title, clean, stamp, false, false)
            val hash = Folding.sha256("${item.pkg}|${Folding.fold(title)}|$clean")
            if (Graph.repo.ingest(item, "td:$id:$mid", 0L, hash)) stats.saved++
            for (offer in sale.offers) {
                if (offer.priceVnd <= 0 || offer.stockStatus == "Hết hàng") continue
                if (distinctPrices.add(Triple(offer.productKey, offer.planDuration, offer.priceVnd))) {
                    if (distinctPrices.size == 1) stats.withPrice++
                    stats.offers++
                }
            }
        }

        suspend fun select(key: MenuKey?, context: String): MenuWalk.Page? {
            if (!permitted() || Graph.repo.blockedTelegram(title)) return null
            if (key != null) {
                val current = message(id, key.message) ?: return null
                if (!key.safe || key !in keys(current)) return null
                old[current.id] = signature(current)
                if (key.payload == null) {
                    val chat = call(TdApi.GetChat().apply { chatId = id }) as? TdApi.Chat ?: return null
                    if (chat.replyMarkupMessageId != key.message) return null
                }
            }
            if (!permitted()) return null
            val sentAt = System.currentTimeMillis()
            val code = key?.payload
            val answer = if (key == null || code == null) {
                val caption = key?.label ?: "/menu"
                call(TdApi.SendMessage().apply {
                    chatId = id
                    options = TdApi.MessageSendOptions().apply { disableNotification = true }
                    inputMessageContent = TdApi.InputMessageText().apply {
                        text = TdApi.FormattedText().apply { text = caption }
                    }
                })
            } else {
                withTimeoutOrNull(3500L) {
                    call(TdApi.GetCallbackQueryAnswer().apply {
                        chatId = id
                        messageId = key.message
                        payload = TdApi.CallbackQueryPayloadData().apply { data = code.toByteArray() }
                    })
                }
            }
            if (answer is TdApi.Error) {
                if (answer.code == 429) vault.edit().putLong("menu_pause", System.currentTimeMillis() + 86_400_000L).apply()
                return null
            }
            val popup = (answer as? TdApi.CallbackQueryAnswer)?.text.orEmpty()
            if (popup.isNotBlank() && key != null) save(popup, key.message, context, System.currentTimeMillis())
            for (attempt in 0..3) {
                delay(if (attempt == 0) 800L else 1150L)
                if (!permitted()) return null
                val list = recent(id, 10).toMutableList()
                if (key != null && key.payload != null && list.none { it.id == key.message })
                    message(id, key.message)?.let { list.add(it) }
                val changed = list.filter { m ->
                    val previous = old[m.id]
                    val ts = maxOf(m.date, m.editDate) * 1000L
                    (ts >= sentAt - 2000 || (previous != null && key?.message == m.id)) &&
                        (previous == null || previous != signature(m))
                }
                if (changed.isEmpty()) continue
                val buttons = mutableListOf<MenuKey>()
                for (m in changed) {
                    old[m.id] = signature(m)
                    val text = body(m)
                    val ts = maxOf(m.date, m.editDate) * 1000L
                    save(text, m.id, context, if (ts in started - 2000..System.currentTimeMillis()) ts else System.currentTimeMillis())
                    buttons.addAll(keys(m))
                }
                // A bot can send "loading" before a second message containing the catalogue.
                if (buttons.isEmpty() && attempt < 3 &&
                    changed.none { MenuQuotes.extract(body(it), context) != null }) continue
                return MenuWalk.Page(buttons, changed.joinToString("\n") { body(it) })
            }
            return if (popup.isNotBlank() && MenuQuotes.extract(popup, context) != null)
                MenuWalk.Page(emptyList(), popup) else null
        }

        val root = (if (reuse) {
            history.lastOrNull { m ->
                maxOf(m.date, m.editDate) * 1000L >= previous - 2000L &&
                    keys(m).any { it.safe && !it.back }
            }?.let { MenuWalk.Page(keys(it), body(it)) }
        } else select(null, "")) ?: run { stats.incomplete++; return }
        stats.replied++
        val walk = MenuWalk(offset)
        try {
            walk.run(root, ::select)
        } finally {
            stats.opened += walk.opened
            if (walk.limited || walk.missing > 0 || distinctPrices.isEmpty()) stats.incomplete++
        }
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
        val stats = MenuStats()
        val completed = withTimeoutOrNull(300_000L) {
            for ((id, title) in shops.sortedBy { vault.getLong("menu-${it.first}", 0L) }) {
                if (!permitted()) break
                try {
                    if (withTimeoutOrNull(45_000L) { browse(id, title, stats); true } == null) partial = true
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { partial = true }
            }
            true
        }
        if (completed == null || stats.attempted < shops.size || stats.incomplete > 0) partial = true
        return "Telegram · ${stats.replied}/${shops.size} menu nhận được · ${stats.opened} mục đã mở · " +
            "${stats.offers} giá từ ${stats.withPrice} bot · $checked cuộc trò chuyện · ${added + stats.saved} tin bán mới" +
            if (partial || ids.size >= 400) " · Có thể chưa đủ" else ""
    }
}
