package com.inboxbrain.app.data

import android.content.Context
import androidx.room.withTransaction
import com.inboxbrain.app.collector.Extracted
import com.inboxbrain.app.collector.MessageFilter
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
import com.inboxbrain.app.domain.HistoryShop
import com.inboxbrain.app.domain.TelegramShopLink
import com.inboxbrain.app.domain.ShopLinks
import com.inboxbrain.app.domain.TaskType

class Repo(private val db: InboxDb) {
    private val dao get() = db.inboxDao()

    suspend fun ingest(e: Extracted, nkey: String, un: Long, msgHash: String) {
        val normTitle = ThreadNormalizer.normalizeTitle(e.title, e.pkg)
        val titleSearch = Folding.fold(normTitle)
        val previewText = e.body.trim().take(160)
        val tk = ThreadNormalizer.threadKey(e.pkg, normTitle)
        val looksShop = !e.isOutgoing && !e.collapsed && ShopPriceParser.looksLikeShop(e.pkg, normTitle, e.body)
        val parsedOffers = if (looksShop) ShopPriceParser.parseOffers(e.body, normTitle, knownOnly = true) else emptyList()
        // Chi tu dong chuyen sang Shop khi thuc su boc duoc >= 1 san pham/gia -> khong bao gio bi an mat tin!
        val pricedShop = looksShop && parsedOffers.isNotEmpty()
        val detectedUser = if (ShopPriceParser.isTelegram(e.pkg)) ShopPriceParser.extractUsername(normTitle).orEmpty() else ""

        db.withTransaction {
            val existingId = dao.findConv(e.pkg, tk)
            // Keep inventory-only alerts from selected shops out of personal unread counts.
            val autoShop = pricedShop || (!e.isOutgoing && !e.collapsed &&
                ShopPriceParser.isShopSource(e.pkg) && normTitle != e.pkg &&
                dao.importedShopCount(e.pkg, normTitle) == 1)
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
            val shopUsername = conv?.shop_username.orEmpty().ifBlank { detectedUser }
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
                    val offers = if (e.isOutgoing || e.collapsed) emptyList() else parsedOffers.ifEmpty {
                        ShopPriceParser.parseOffers(e.body, normTitle, knownOnly = true)
                    }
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

    // One compact source message per selected quote. No unread badges, tasks or inferred identity.
    suspend fun saveHistory(shops: List<HistoryShop>, onlyEnabled: Boolean = false): Int = db.withTransaction {
        var added = 0
        for (shop in shops) {
            val pkg = shop.pkg
            val tk = "export:" + Folding.sha256(shop.key)
            val title = ThreadNormalizer.normalizeTitle(shop.title, pkg)
            val search = Folding.fold(title)
            val existing = dao.findConv(pkg, tk)
            if (onlyEnabled && (existing == null || dao.getConversation(existing)?.is_shop != true)) continue
            val convId = existing ?: dao.insertConversation(
                Conversation(app_pkg = pkg, thread_key = tk, title = title, title_search = search,
                    last_ts = 0L, is_shop = true)
            )
            val binding = dao.getConversation(convId)?.shop_username.orEmpty()
                .ifBlank { shop.destination.ifBlank { TelegramShopLink.fromExport(shop.key).orEmpty() } }
            // Keep the peer id on the conversation only, even when every price is a duplicate.
            dao.updateConvShop(convId, true, binding)
            val username = TelegramShopLink.username(binding).orEmpty()
            for ((messageId, ts, offer) in shop.quotes) {
                val key = "$tk:$messageId"
                val body = listOf(offer.productName, offer.planDuration, offer.rawLine)
                    .filter { it.isNotBlank() }.joinToString(" · ")
                val hash = Folding.sha256("$key|$body|${offer.priceVnd}|${offer.unitLabel}|${offer.stockStatus}" + offer.saleUrl?.let { "|$it" }.orEmpty())
                val msgId = dao.insertMessage(Message(
                    conv_id = convId, sender = title, body = body, body_search = Folding.fold(body),
                    ts = ts, pkg = pkg, nkey = key, hash = hash, un = 0,
                ))
                if (msgId == -1L) continue
                dao.touchConv(convId, title, search, body.take(160), ts)
                if (dao.insertShopOffer(toEntity(convId, msgId, pkg, title, username, ts, offer)) != -1L) added++
            }
        }
        added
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
        shop_username = o.saleUrl ?: TelegramShopLink.username(fallbackUser).orEmpty(),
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
            if (conv.thread_key.startsWith("export:")) return@withTransaction
            if (isShop) {
                dao.deleteTasksInConv(convId)
                val msgs = dao.recentMessagesInConv(convId, 100)
                val finalUser = cleanUser.ifBlank { conv.shop_username }
                for (m in msgs) {
                    if (m.is_outgoing || m.collapsed) continue
                    val offers = ShopPriceParser.parseOffers(m.body, conv.title, knownOnly = true)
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
            dao.updateOffersUsername(convId, TelegramShopLink.username(clean).orEmpty())
        }
    }

    suspend fun rescanRecentMessages(limit: Int = 300): Int {
        val msgs = dao.recentMessages(limit).reversed()
        var added = 0
        db.withTransaction {
            val convCache = mutableMapOf<Long, Conversation?>()
            for (m in msgs) {
                val conv = convCache.getOrPut(m.conv_id) { dao.getConversation(m.conv_id) } ?: continue
                if (m.nkey.startsWith("export:") || m.pkg in MessageFilter.musicPackages) continue
                if (conv.is_shop) {
                    if (m.is_outgoing || m.collapsed) continue
                    val offers = ShopPriceParser.parseOffers(m.body, conv.title, knownOnly = true)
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
        val unread = dao.unreadConversationsSnapshot(MessageFilter.musicPackages)
        val tasks = dao.openTasksSnapshot(MessageFilter.musicPackages)
        return DigestBuilder.build(unread, tasks) { pkg -> Graph.appName(pkg) }
    }

    suspend fun saveDraft(draft: DraftReply): Long = dao.insertDraft(draft)
    suspend fun updateDraftText(id: Long, text: String) = dao.updateDraftText(id, text)
    suspend fun setDraftStatus(id: Long, status: Int) = dao.setDraftStatus(id, status)
    fun observePendingDrafts() = dao.observePendingDrafts()
    fun observeVisibleDrafts() = dao.observeVisibleDrafts()
    fun observeOpenTaskCount() = dao.observeOpenTaskCount(MessageFilter.musicPackages)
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
    fun observeConversations() = dao.observeConversations(MessageFilter.musicPackages)
    fun observeMessages(convId: Long) = dao.observeMessages(convId)
    fun observeOpenTasks() = dao.observeOpenTasks(MessageFilter.musicPackages)
    fun observeVisibleTasks() = dao.observeVisibleTasks(MessageFilter.musicPackages)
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
            .filterNot { it.pkg in MessageFilter.musicPackages }
            .distinctBy { it.id }
            .sortedByDescending { it.ts }
            .take(100)
    }
}
