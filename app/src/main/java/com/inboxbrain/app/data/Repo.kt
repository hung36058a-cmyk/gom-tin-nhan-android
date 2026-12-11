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
import com.inboxbrain.app.domain.RuleExtractor
import com.inboxbrain.app.domain.ShopPriceParser
import com.inboxbrain.app.domain.TaskType

class Repo(private val db: InboxDb) {
    private val dao get() = db.inboxDao()

    suspend fun ingest(e: Extracted, nkey: String, un: Long, msgHash: String) {
        val normTitle = ThreadNormalizer.normalizeTitle(e.title, e.pkg)
        val tk = ThreadNormalizer.threadKey(e.pkg, normTitle)
        val autoShop = ShopPriceParser.looksLikeShop(e.pkg, normTitle, e.body)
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
                    last_ts = e.ts,
                    is_shop = autoShop,
                    shop_username = detectedUser,
                )
            )
            dao.touchConv(convId, normTitle, e.ts)

            val conv = dao.getConversation(convId)
            val isShopConv = (conv?.is_shop == true) || autoShop
            val shopUsername = detectedUser.ifBlank { conv?.shop_username.orEmpty() }
            if (isShopConv && (conv?.is_shop != true || (detectedUser.isNotBlank() && conv.shop_username.isBlank()))) {
                dao.updateConvShop(convId, true, shopUsername)
            }

            // Chi boc viec can lam cho tin ca nhan (khong boc cho shop bao gia Telegram de tranh rac)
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
                    val offers = ShopPriceParser.parseOffers(e.body, normTitle)
                    for (o in offers) {
                        dao.insertShopOffer(
                            ShopOffer(
                                conv_id = convId,
                                msg_id = inserted,
                                pkg = e.pkg,
                                shop_name = normTitle,
                                shop_username = (o.shopUsername ?: shopUsername),
                                product_name = o.productName,
                                product_key = o.productKey,
                                plan_duration = o.planDuration,
                                price_vnd = o.priceVnd,
                                price_display = o.priceDisplay,
                                stock_status = o.stockStatus,
                                raw_line = o.rawLine,
                                ts = e.ts,
                            )
                        )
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

    // Gan/go nhan "Shop bao gia" thu cong cho 1 hoi thoai + quet lai gia ngay
    suspend fun setConversationShop(convId: Long, isShop: Boolean, username: String = "") {
        db.withTransaction {
            val conv = dao.getConversation(convId) ?: return@withTransaction
            val cleanUser = username.trim().removePrefix("@")
            dao.updateConvShop(convId, isShop, cleanUser)
            if (isShop) {
                // Bo task rac & boc gia tu lich su tin nhan trong hoi thoai nay
                dao.deleteTasksInConv(convId)
                val msgs = dao.recentMessagesInConv(convId, 100)
                val finalUser = cleanUser.ifBlank { conv.shop_username }
                for (m in msgs) {
                    val offers = ShopPriceParser.parseOffers(m.body, conv.title)
                    for (o in offers) {
                        dao.insertShopOffer(
                            ShopOffer(
                                conv_id = convId,
                                msg_id = m.id,
                                pkg = m.pkg,
                                shop_name = conv.title,
                                shop_username = (o.shopUsername ?: finalUser),
                                product_name = o.productName,
                                product_key = o.productKey,
                                plan_duration = o.planDuration,
                                price_vnd = o.priceVnd,
                                price_display = o.priceDisplay,
                                stock_status = o.stockStatus,
                                raw_line = o.rawLine,
                                ts = m.ts,
                            )
                        )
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
                        val res = dao.insertShopOffer(
                            ShopOffer(
                                conv_id = m.conv_id,
                                msg_id = m.id,
                                pkg = m.pkg,
                                shop_name = conv.title,
                                shop_username = (o.shopUsername ?: conv.shop_username),
                                product_name = o.productName,
                                product_key = o.productKey,
                                plan_duration = o.planDuration,
                                price_vnd = o.priceVnd,
                                price_display = o.priceDisplay,
                                stock_status = o.stockStatus,
                                raw_line = o.rawLine,
                                ts = m.ts,
                            )
                        )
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

    // Tao du lieu mau de test tron ven tat ca tinh nang (rat tien cho gia lap tren laptop!)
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
            // 3 shop Telegram bao gia SaaS / API de test So sanh gia re nhat + nut Mo shop
            Extracted(
                pkg = "org.telegram.messenger",
                title = "Kho Acc SaaS Giá Rẻ Bot",
                sender = "Kho Acc SaaS Giá Rẻ Bot",
                body = "🔥 RESTOCK HÔM NAY (@khoaccsaas_bot)\nChatGPT Plus 1 tháng: 95k (còn hàng)\nClaude Pro 1 tháng: 165k (còn hàng)\nCursor Pro 1 tháng: 190k (còn hàng)",
                ts = now - 10 * 60_000L,
                isOutgoing = false,
                collapsed = false,
            ),
            Extracted(
                pkg = "org.telegram.messenger",
                title = "Shop API & AI Key 247",
                sender = "Shop API & AI Key 247",
                body = "⚡ Cập nhật giá t.me/shopapikey247_bot\nChatGPT Plus 1 tháng - 79k - còn hàng\nClaude Pro 1 tháng - 150k - còn hàng\nOpenAI API 10$ credit - 110k - còn hàng",
                ts = now - 6 * 60_000L,
                isOutgoing = false,
                collapsed = false,
            ),
            Extracted(
                pkg = "org.telegram.messenger",
                title = "Digital Market VIP Bot",
                sender = "Digital Market VIP Bot",
                body = "✅ Mới về kho @digitalmarketvip_bot\nChatGPT Plus 1 tháng: 85.000đ\nCursor Pro 1 tháng: 169k\nCanva Pro 1 năm: 45k",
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

    // --- Drafts (P3 Approval Queue) ---
    suspend fun saveDraft(draft: DraftReply): Long = dao.insertDraft(draft)
    suspend fun updateDraftText(id: Long, text: String) = dao.updateDraftText(id, text)
    suspend fun setDraftStatus(id: Long, status: Int) = dao.setDraftStatus(id, status)
    fun observePendingDrafts() = dao.observePendingDrafts()
    fun observeVisibleDrafts() = dao.observeVisibleDrafts()

    // --- ShopOffers ---
    fun observeShopOffers() = dao.observeShopOffers()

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
        val fts = Folding.toFtsQuery(raw)
        if (fts.isBlank()) return emptyList()
        return dao.search(fts)
    }
}
