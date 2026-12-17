package com.inboxbrain.app.data

import android.content.Context
import androidx.room.withTransaction
import kotlinx.coroutines.flow.flatMapLatest
import com.inboxbrain.app.collector.Extracted
import com.inboxbrain.app.collector.MessageFilter
import com.inboxbrain.app.collector.ThreadNormalizer
import com.inboxbrain.app.core.Folding
import com.inboxbrain.app.core.Graph
import com.inboxbrain.app.core.Prefs
import com.inboxbrain.app.data.db.Conversation
import com.inboxbrain.app.data.db.InboxDb
import com.inboxbrain.app.data.db.Message
import com.inboxbrain.app.data.db.SeenApp
import com.inboxbrain.app.data.db.SaleIndex
import com.inboxbrain.app.data.db.BlockedSource
import com.inboxbrain.app.core.AppFilter
import com.inboxbrain.app.domain.SaleFilter
import com.inboxbrain.app.work.ShopSync
import com.inboxbrain.app.data.db.ShopOffer
import com.inboxbrain.app.domain.DigestBuilder
import com.inboxbrain.app.domain.DigestSummary
import com.inboxbrain.app.domain.ParsedShopOffer
import com.inboxbrain.app.domain.ShopPriceParser
import com.inboxbrain.app.domain.TelegramShopLink
import com.inboxbrain.app.domain.ShopLinks

class Repo(private val db: InboxDb) {
    private val dao get() = db.inboxDao()

    private val packages = AppFilter.DEFAULT_ALLOWED_PACKAGES
    private fun platform(pkg: String) = if (pkg == ShopLinks.ZALO) pkg else ShopLinks.TELEGRAM

    suspend fun blockedTelegram(title: String) = dao.isBlocked(ShopLinks.TELEGRAM, Folding.fold(title))

    // Filter before creating a conversation, caching an action, or persisting any text.
    suspend fun ingest(e: Extracted, nkey: String, un: Long, msgHash: String): Boolean {
        if (!ShopSync.acceptTime(e.ts) || !Prefs.isAppEnabled(Graph.app, e.pkg) || nkey.startsWith("demo_")) return false
        val title = ThreadNormalizer.normalizeTitle(e.title, e.pkg)
        val name = Folding.fold(title)
        val sale = SaleFilter.classify(e.pkg, title, e.body, e.isOutgoing, e.collapsed) ?: return false
        val tk = ThreadNormalizer.threadKey(e.pkg, title)
        val user = if (ShopPriceParser.isTelegram(e.pkg)) ShopPriceParser.extractUsername(title).orEmpty() else ""
        val id = db.withTransaction {
            if (dao.isBlocked(platform(e.pkg), name) || !Prefs.isAppEnabled(Graph.app, e.pkg))
                return@withTransaction -1L
            if (ShopPriceParser.isTelegram(e.pkg) &&
                dao.duplicateTelegram(msgHash, e.ts, nkey.startsWith("td:"), nkey)) return@withTransaction -1L
            val existing = dao.existingSenders(msgHash, e.ts)
            if (existing.count { it.sender == e.sender && !it.is_outgoing } > un) return@withTransaction -1L
            val convId = dao.findConv(e.pkg, tk) ?: dao.insertConversation(Conversation(
                app_pkg = e.pkg, thread_key = tk, title = title, title_search = name,
                last_ts = e.ts, is_shop = true, shop_username = user))
            val msgId = dao.insertMessage(Message(
                conv_id = convId, sender = e.sender, body = e.body, body_search = Folding.fold(e.body),
                ts = e.ts, pkg = e.pkg, nkey = nkey, hash = msgHash, un = existing.size.toLong()))
            if (msgId == -1L) return@withTransaction -1L
            dao.touchConv(convId, title, name, e.body.take(160), e.ts)
            dao.updateConvShop(convId, true, "")
            dao.indexSale(SaleIndex(msgId, sale.kind))
            val username = dao.getConversation(convId)?.shop_username.orEmpty()
            for (o in sale.offers) dao.insertShopOffer(toEntity(convId, msgId, e.pkg, title, username, e.ts, o))
            msgId
        }
        return id > 0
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

    suspend fun setConversationShop(convId: Long, isShop: Boolean) {
        db.withTransaction {
            val conv = dao.getConversation(convId) ?: return@withTransaction
            val source = BlockedSource(platform(conv.app_pkg), Folding.fold(conv.title))
            if (isShop) dao.unblock(source.platform, source.name) else dao.block(source)
            dao.enableMatching(packages.filter { platform(it) == source.platform }.toSet(), source.name, isShop)
        }
    }

    suspend fun updateShopUsername(convId: Long, username: String) {
        val clean = username.trim().removePrefix("@")
        db.withTransaction {
            dao.updateConvShop(convId, true, clean)
            dao.updateOffersUsername(convId, TelegramShopLink.username(clean).orEmpty())
        }
    }

    suspend fun lastMessageId() = dao.maxMessageId()
    suspend fun newSalesSince(id: Long) = dao.newSalesSince(id)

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
        return DigestBuilder.build(unread, emptyList()) { pkg -> Graph.appName(pkg) }
    }

    suspend fun brief(since: Long, shops: Boolean) =
        dao.brief(since, shops, MessageFilter.musicPackages)

    fun observeShopCategoryCount() = dao.observeShopCategoryCount()

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun observeShopOffers() = ShopSync.published.flatMapLatest { dao.observeShopOffers(packages, it) }
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun observeSales(query: String, limit: Int) = ShopSync.published.flatMapLatest {
        dao.observeSales(packages, it, "%" + Folding.fold(query.trim()) + "%", limit)
    }
    fun observeTelegramConversations() = dao.observeTelegramConversations(packages)

    suspend fun getConversation(id: Long) = dao.getConversation(id)
    suspend fun recentMessagesInConv(convId: Long, limit: Int = 8) = dao.recentMessagesInConv(convId, limit)
    suspend fun markConvRead(id: Long) = dao.markConvRead(id)
    suspend fun markAllRead() = dao.markAllRead()

    suspend fun selfCandidates() = dao.selfCandidates()
    fun observeConversations() = dao.observeConversations(MessageFilter.musicPackages)
    fun observeMessages(convId: Long) = dao.observeMessages(convId)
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
