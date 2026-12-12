package com.inboxbrain.app.data

import android.content.Context
import androidx.room.withTransaction
import com.inboxbrain.app.collector.Extracted
import com.inboxbrain.app.collector.ThreadNormalizer
import com.inboxbrain.app.core.Folding
import com.inboxbrain.app.core.Graph
import com.inboxbrain.app.core.Prefs
import com.inboxbrain.app.data.db.Conversation
import com.inboxbrain.app.data.db.DraftReply
import com.inboxbrain.app.data.db.InboxDb
import com.inboxbrain.app.data.db.Message
import com.inboxbrain.app.data.db.SeenApp
import com.inboxbrain.app.data.db.SelfName
import com.inboxbrain.app.data.db.ShopOffer
import com.inboxbrain.app.data.db.TaskItem
import com.inboxbrain.app.domain.DigestBuilder
import com.inboxbrain.app.domain.DigestSummary
import com.inboxbrain.app.domain.ExtractedRule
import com.inboxbrain.app.domain.ParsedShopOffer
import com.inboxbrain.app.domain.RuleExtractor
import com.inboxbrain.app.domain.ShopPriceParser
import com.inboxbrain.app.domain.TaskType

class Repo(private val db: InboxDb) {
    private val dao get() = db.inboxDao()

    suspend fun ingest(e: Extracted, nkey: String, un: Long, msgHash: String) {
        val normTitle = ThreadNormalizer.normalizeTitle(e.title, e.pkg)
        val titleSearch = Folding.fold(normTitle)
        val previewText = e.body.trim().take(160)
        val tk = ThreadNormalizer.threadKey(e.pkg, normTitle)
        val looksShop = ShopPriceParser.looksLikeShop(e.pkg, normTitle, e.body)
        val parsedOffers = if (looksShop) ShopPriceParser.parseOffers(e.body, normTitle) else emptyList()
        // Chi tu dong chuyen sang Shop khi thuc su boc duoc >= 1 san pham/gia -> khong bao gio bi an mat tin!
        val autoShop = looksShop && parsedOffers.isNotEmpty()
        val detectedUser = ShopPriceParser.extractUsername(e.body)
            ?: ShopPriceParser.extractUsername(normTitle)
            ?: ""

        db.withTransaction {
            val existingId = dao.findConv(e.pkg, tk)
            val convId = existingId ?: dao.insertConversation(
                Conversation(
                    app_pkg = e.pkg,
                    thread_key = tk,
                    title = normTitle,
                    title_search = titleSearch,
                    last_preview = previewText,
                    last_ts = e.ts,
                    is_shop = autoShop,
                    shop_username = detectedUser,
                )
            )
            dao.touchConv(convId, normTitle, titleSearch, previewText, e.ts)

            val conv = dao.getConversation(convId)
            val isShopConv = (conv?.is_shop == true) || autoShop
            val shopUsername = detectedUser.ifBlank { conv?.shop_username.orEmpty() }
            if (isShopConv && (conv?.is_shop != true || (detectedUser.isNotBlank() && conv.shop_username.isBlank()))) {
                dao.updateConvShop(convId, true, shopUsername)
            }

            val rules = if (isShopConv) emptyList() else RuleExtractor.extract(e.body, e.isOutgoing, e.collapsed)
            val needsReply = rules.any { it.type == TaskType.REPLY }

            val inserted = dao.insertMessage(
                Message(
                    conv_id = convId,
                    sender = e.sender,
                    body = e.body,
                    body_search = Folding.fold(e.body),
                    ts = e.ts,
                    is_outgoing = e.isOutgoing,
                    needs_reply = needsReply,
                    collapsed = e.collapsed,
                    pkg = e.pkg,
                    nkey = nkey,
                    hash = msgHash,
                    un = un,
                )
            )

            if (inserted != -1L) {
                if (isShopConv) {
                    val offers = parsedOffers.ifEmpty { ShopPriceParser.parseOffers(e.body, normTitle) }
                    for (o in offers) {
                        dao.insertShopOffer(toEntity(convId, inserted, e.pkg, normTitle, shopUsername, e.ts, o))
                    }
                } else {
                    if (e.isOutgoing) {
                        dao.resolveReplyTasksInConv(convId)
                    } else {
                        dao.bumpUnread(convId)
                    }
                    saveRulesLocked(convId, inserted, e.pkg, normTitle, e.sender, e.body, e.ts, rules)
                }
            }

            if (e.isOutgoing && !e.sender.isNullOrBlank()) {
                val exist = dao.findSelf(e.pkg, e.sender)
                if (exist == null) dao.insertSelf(SelfName(pkg = e.pkg, name = e.sender, count = 1))
                else dao.bumpSelf(exist.id)
            }
        }
    }

    private fun toEntity(
        convId: Long,
        msgId: Long,
        pkg: String,
        shopName: String,
        fallbackUser: String,
        ts: Long,
        o: ParsedShopOffer,
    ) = ShopOffer(
        conv_id = convId,
        msg_id = msgId,
        pkg = pkg,
        shop_name = shopName,
        shop_username = (o.shopUsername ?: fallbackUser),
        product_name = o.productName,
        product_key = o.productKey,
        plan_duration = o.planDuration,
        price_vnd = o.priceVnd,
        price_display = o.priceDisplay,
        unit_qty = o.unitQty,
        unit_label = o.unitLabel,
        unit_price_vnd = o.unitPriceVnd,
        unit_price_display = o.unitPriceDisplay,
        stock_status = o.stockStatus,
        raw_line = o.rawLine,
        ts = ts,
    )

    private suspend fun saveRulesLocked(
        convId: Long,
        msgId: Long,
        pkg: String,
        convTitle: String,
        sender: String?,
        body: String,
        ts: Long,
        rules: List<ExtractedRule>,
    ): Int {
        var added = 0
        val snippet = body.trim().take(240)
        for (r in rules) {
            if (r.type == TaskType.REPLY) {
                val existing = dao.findOpenReplyTask(convId)
                if (existing != null) {
                    if (ts >= existing.ts) {
                        dao.updateTask(existing.id, msgId, sender, r.highlight, snippet, ts)
                    }
                } else {
                    val res = dao.insertTask(
                        TaskItem(
                            conv_id = convId,
                            msg_id = msgId,
                            pkg = pkg,
                            conv_title = convTitle,
                            sender = sender,
                            type = r.type,
                            highlight = r.highlight,
                            snippet = snippet,
                            ts = ts,
                        )
                    )
                    if (res != -1L) added++
                }
            } else {
                val res = dao.insertTask(
                    TaskItem(
                        conv_id = convId,
                        msg_id = msgId,
                        pkg = pkg,
                        conv_title = convTitle,
                        sender = sender,
                        type = r.type,
                        highlight = r.highlight,
                        snippet = snippet,
                        ts = ts,
                    )
                )
                if (res != -1L) added++
            }
        }
        return added
    }

    suspend fun setConversationShop(convId: Long, isShop: Boolean, username: String = "") {
        db.withTransaction {
            val conv = dao.getConversation(convId) ?: return@withTransaction
            val cleanUser = username.trim().removePrefix("@")
            dao.updateConvShop(convId, isShop, cleanUser)
            if (isShop) {
                dao.deleteTasksInConv(convId)
                val msgs = dao.recentMessagesInConv(convId, 100)
                val finalUser = cleanUser.ifBlank { conv.shop_username }
                for (m in msgs) {
                    val offers = ShopPriceParser.parseOffers(m.body, conv.title)
                    for (o in offers) {
                        dao.insertShopOffer(toEntity(convId, m.id, m.pkg, conv.title, finalUser, m.ts, o))
                    }
                }
                if (finalUser.isNotBlank()) dao.updateOffersUsername(convId, finalUser)
            } else {
                dao.deleteOffersInConv(convId)
            }
        }
    }

    suspend fun updateShopUsername(convId: Long, username: String) {
        val clean = username.trim().removePrefix("@")
        db.withTransaction {
            dao.updateConvShop(convId, true, clean)
            dao.updateOffersUsername(convId, clean)
        }
    }

    suspend fun rescanRecentMessages(limit: Int = 300): Int {
        val msgs = dao.recentMessages(limit).reversed()
        var added = 0
        db.withTransaction {
            val convCache = mutableMapOf<Long, Conversation?>()
            for (m in msgs) {
                val conv = convCache.getOrPut(m.conv_id) { dao.getConversation(m.conv_id) } ?: continue
                if (conv.is_shop) {
                    val offers = ShopPriceParser.parseOffers(m.body, conv.title)
                    for (o in offers) {
                        val res = dao.insertShopOffer(toEntity(m.conv_id, m.id, m.pkg, conv.title, conv.shop_username, m.ts, o))
                        if (res != -1L) added++
                    }
                    continue
                }
                if (m.is_outgoing) {
                    dao.resolveReplyTasksInConv(m.conv_id)
                    continue
                }
                val rules = RuleExtractor.extract(m.body, m.is_outgoing, m.collapsed)
                if (rules.isNotEmpty()) {
                    added += saveRulesLocked(
                        convId = m.conv_id,
                        msgId = m.id,
                        pkg = m.pkg,
                        convTitle = conv.title,
                        sender = m.sender,
                        body = m.body,
                        ts = m.ts,
                        rules = rules,
                    )
                }
            }
        }
        return added
    }

    suspend fun recordSeenApp(pkg: String, label: String, ts: Long) {
        val exist = dao.findSeenApp(pkg)
        if (exist == null) {
            dao.insertSeenApp(SeenApp(pkg = pkg, label = label, last_ts = ts, noti_count = 1))
        } else {
            dao.touchSeenApp(pkg, label, ts)
        }
    }

    suspend fun purgeDisabledApps(ctx: Context): Int {
        val disabled = dao.allStoredPackages().filter { !Prefs.isAppEnabled(ctx, it) }
        if (disabled.isEmpty()) return 0
        db.withTransaction {
            dao.deleteTasksByPackages(disabled)
            dao.deleteOffersByPackages(disabled)
            dao.deleteDraftsByPackages(disabled)
            dao.deleteMessagesByPackages(disabled)
            dao.deleteConversationsByPackages(disabled)
        }
        return disabled.size
    }

    suspend fun seedDemoData() {
        val now = System.currentTimeMillis()
        val samples = listOf(
            Extracted(
                pkg = "com.zing.zalo",
                title = "Anh Minh (Công việc)",
                sender = "Anh Minh",
                body = "Chiều mai 14h30 họp chốt kế hoạch nhé, nhớ gửi file trước 12h trưa được không?",
                ts = now - 25 * 60_000L,
                isOutgoing = false,
                collapsed = false,
            ),
            Extracted(
                pkg = "com.facebook.orca",
                title = "Lan Nguyễn",
                sender = "Lan Nguyễn",
                body = "Bạn chuyển khoản giúp mình 350k tiền đặt đồ ăn vào STK 1903456789 Techcombank nha!",
                ts = now - 18 * 60_000L,
                isOutgoing = false,
                collapsed = false,
            ),
            Extracted(
                pkg = "com.zing.zalo",
                title = "Shipper Giao Hàng",
                sender = "Shipper Giao Hàng",
                body = "Đơn hàng mã vận đơn SPXVN049281726 đang giao tới địa chỉ số 12 đường Nguyễn Huệ, Quận 1 nha anh.",
                ts = now - 12 * 60_000L,
                isOutgoing = false,
                collapsed = false,
            ),
            // 3 shop Telegram voi nhieu goi/don vi khac nhau de test so sanh gia RE NHAT TREN TUNG DON VI
            Extracted(
                pkg = "org.telegram.messenger",
                title = "Kho Acc SaaS Giá Rẻ Bot",
                sender = "Kho Acc SaaS Giá Rẻ Bot",
                body = "🔥 RESTOCK HÔM NAY (@khoaccsaas_bot)\nSpotify Premium 1 tháng: 35k (còn hàng)\nClaude API 5$ credit: 110k (còn hàng)\nChatGPT Plus 1 tháng: 95k (còn hàng)\nCursor Pro 1 tháng: 190k (còn hàng)",
                ts = now - 10 * 60_000L,
                isOutgoing = false,
                collapsed = false,
            ),
            Extracted(
                pkg = "org.telegram.messenger",
                title = "Shop API & AI Key 247",
                sender = "Shop API & AI Key 247",
                body = "⚡ Cập nhật giá t.me/shopapikey247_bot\nSpotify Premium 1 năm: 240k (còn hàng)\nClaude API 10$ credit: 180k (còn hàng)\nChatGPT Plus 1 tháng: 79k (còn hàng)",
                ts = now - 6 * 60_000L,
                isOutgoing = false,
                collapsed = false,
            ),
            Extracted(
                pkg = "org.telegram.messenger",
                title = "Digital Market VIP Bot",
                sender = "Digital Market VIP Bot",
                body = "✅ Mới về kho @digitalmarketvip_bot\nSpotify Premium 3 tháng: 75k (còn hàng)\nClaude API 20$ credit: 340k (còn hàng)\nChatGPT Plus 3 tháng: 255k (còn hàng)\nCursor Pro 1 tháng: 169k (còn hàng)",
                ts = now - 3 * 60_000L,
                isOutgoing = false,
                collapsed = false,
            ),
        )
        samples.forEachIndexed { idx, e ->
            val nkey = "demo_$idx"
            val h = Folding.sha256("${e.pkg}|$nkey|${e.body}")
            ingest(e, nkey, 0L, h)
        }
    }

    suspend fun clearDemoData() {
        db.withTransaction {
            dao.deleteDemoTasks()
            dao.deleteDemoOffers()
            dao.deleteDemoDrafts()
            dao.deleteDemoConvs()
            dao.deleteDemoMessages()
        }
    }

    suspend fun buildDigest(): DigestSummary {
        val unread = dao.unreadConversationsSnapshot()
        val tasks = dao.openTasksSnapshot()
        return DigestBuilder.build(unread, tasks) { pkg -> Graph.appName(pkg) }
    }

    suspend fun saveDraft(draft: DraftReply): Long = dao.insertDraft(draft)
    suspend fun updateDraftText(id: Long, text: String) = dao.updateDraftText(id, text)
    suspend fun setDraftStatus(id: Long, status: Int) = dao.setDraftStatus(id, status)
    fun observePendingDrafts() = dao.observePendingDrafts()
    fun observeVisibleDrafts() = dao.observeVisibleDrafts()
    fun observeOpenTaskCount() = dao.observeOpenTaskCount()
    fun observePendingDraftCount() = dao.observePendingDraftCount()
    fun observeShopCategoryCount() = dao.observeShopCategoryCount()

    fun observeShopOffers() = dao.observeShopOffers()
    fun observeTelegramConversations() = dao.observeTelegramConversations()

    suspend fun getConversation(id: Long) = dao.getConversation(id)
    suspend fun recentMessagesInConv(convId: Long, limit: Int = 8) = dao.recentMessagesInConv(convId, limit)
    suspend fun markConvRead(id: Long) = dao.markConvRead(id)
    suspend fun markAllRead() = dao.markAllRead()
    suspend fun setTaskStatus(id: Long, status: Int) = dao.setTaskStatus(id, status)
    suspend fun resolveReplyTasksInConv(convId: Long) = dao.resolveReplyTasksInConv(convId)

    suspend fun selfCandidates() = dao.selfCandidates()
    fun observeConversations() = dao.observeConversations()
    fun observeMessages(convId: Long) = dao.observeMessages(convId)
    fun observeOpenTasks() = dao.observeOpenTasks()
    fun observeVisibleTasks() = dao.observeVisibleTasks()
    fun observeConvOpenTasks(convId: Long) = dao.observeConvOpenTasks(convId)
    fun observeSeenApps() = dao.observeSeenApps()

    suspend fun search(raw: String): List<Message> {
        val folded = Folding.fold(raw).trim()
        if (folded.isBlank()) return emptyList()
        val ftsQuery = Folding.toFtsQuery(raw)
        val ftsHits = if (ftsQuery.isNotBlank()) {
            try { dao.searchFts(ftsQuery) } catch (_: Exception) { emptyList() }
        } else {
            emptyList()
        }
        val likeHits = try {
            dao.searchLike("%$folded%")
        } catch (_: Exception) {
            emptyList()
        }
        return (ftsHits + likeHits)
            .distinctBy { it.id }
            .sortedByDescending { it.ts }
            .take(100)
    }
}
