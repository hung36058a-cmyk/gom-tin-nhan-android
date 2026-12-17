package com.inboxbrain.app.data.db

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

data class ConvRow(
    @Embedded val c: Conversation,
    val preview: String?,
    val open_tasks: Int = 0,
)

data class MessageSender(val sender: String?, val is_outgoing: Boolean)

data class SourcedOffer(@Embedded val offer: ShopOffer, val source_key: String, val source_message: String)

data class SaleRow(@Embedded val message: Message, val title: String, val kind: String)

@Dao
interface InboxDao {
    @Query("""SELECT EXISTS(SELECT 1 FROM messages WHERE hash=:hash AND ts BETWEEN :ts-60000 AND :ts+60000
        AND ((nkey LIKE 'td:%') != :fromApi OR (nkey=:key AND ts=:ts)))""")
    suspend fun duplicateTelegram(hash: String, ts: Long, fromApi: Boolean, key: String): Boolean

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun indexSale(row: SaleIndex): Long

    @Query("SELECT EXISTS(SELECT 1 FROM blocked_sources WHERE platform = :platform AND name = :name)")
    suspend fun isBlocked(platform: String, name: String): Boolean

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun block(row: BlockedSource)

    @Query("DELETE FROM blocked_sources WHERE platform = :platform AND name = :name")
    suspend fun unblock(platform: String, name: String)

    @Query("UPDATE conversations SET is_shop = :enabled WHERE app_pkg IN (:packages) AND title_search = :name")
    suspend fun enableMatching(packages: Set<String>, name: String, enabled: Boolean)

    @Query("""SELECT m.*, c.title, s.kind FROM messages m JOIN sale_index s ON s.msg_id=m.id
        JOIN conversations c ON c.id=m.conv_id WHERE c.is_shop=1 AND m.pkg IN (:packages) AND m.id <= :published
        AND (m.body_search LIKE :pattern OR c.title_search LIKE :pattern)
        ORDER BY m.ts DESC, m.id DESC LIMIT :limit""")
    fun observeSales(packages: Set<String>, published: Long, pattern: String, limit: Int): Flow<List<SaleRow>>

    @Query("""SELECT COUNT(*) FROM sale_index s JOIN messages m ON m.id=s.msg_id
        JOIN conversations c ON c.id=m.conv_id WHERE s.msg_id>:id AND c.is_shop=1""")
    suspend fun newSalesSince(id: Long): Int

    @Query("SELECT COALESCE(MAX(id),0) FROM messages")
    suspend fun maxMessageId(): Long

    @Query("SELECT id FROM conversations WHERE app_pkg = :pkg AND thread_key = :tk LIMIT 1")
    suspend fun findConv(pkg: String, tk: String): Long?

    @Query("SELECT COUNT(*) FROM conversations WHERE app_pkg = :pkg AND title = :title AND is_shop = 1 AND thread_key LIKE 'export:%'")
    suspend fun importedShopCount(pkg: String, title: String): Int

    @Query("SELECT * FROM conversations WHERE id = :id LIMIT 1")
    suspend fun getConversation(id: Long): Conversation?

    @Insert
    suspend fun insertConversation(c: Conversation): Long

    @Query(
        "UPDATE conversations SET last_ts = CASE WHEN :ts > last_ts THEN :ts ELSE last_ts END, " +
            "title = CASE WHEN :title = '' THEN title ELSE :title END, " +
            "title_search = CASE WHEN :titleSearch = '' THEN title_search ELSE :titleSearch END, " +
            "last_preview = CASE WHEN :ts >= last_ts AND :preview != '' THEN :preview ELSE last_preview END " +
            "WHERE id = :id"
    )
    suspend fun touchConv(id: Long, title: String, titleSearch: String, preview: String, ts: Long)

    @Query("UPDATE conversations SET unread_count = unread_count + 1 WHERE id = :id")
    suspend fun bumpUnread(id: Long)

    @Query("UPDATE conversations SET unread_count = 0 WHERE id = :id")
    suspend fun markConvRead(id: Long)

    @Query("UPDATE conversations SET unread_count = 0")
    suspend fun markAllRead()

    @Query(
        "UPDATE conversations SET is_shop = :isShop, " +
            "shop_username = CASE WHEN :username != '' THEN :username ELSE shop_username END " +
            "WHERE id = :id"
    )
    suspend fun updateConvShop(id: Long, isShop: Boolean, username: String)

    @Query("SELECT sender, is_outgoing FROM messages WHERE hash = :hash AND ts = :ts")
    suspend fun existingSenders(hash: String, ts: Long): List<MessageSender>

    // IGNORE: insert trung (onNotificationPosted ban lai / backfill) -> tra -1, khong tinh unread
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMessage(m: Message): Long

    @Query(
        "SELECT c.*, c.last_preview AS preview, 0 AS open_tasks " +
            "FROM conversations c " +
            "WHERE (c.is_shop = 0 OR c.app_pkg IN ('com.zing.zalo','com.facebook.orca','com.facebook.mlite')) AND c.app_pkg NOT IN (:media) AND c.thread_key NOT LIKE 'export:%' ORDER BY c.last_ts DESC"
    )
    fun observeConversations(media: Set<String>): Flow<List<ConvRow>>

    @Query("""SELECT m.id, m.conv_id AS conv, c.title, m.pkg, m.sender, m.body, m.ts, m.is_outgoing AS outgoing
        FROM messages m JOIN conversations c ON c.id = m.conv_id
        WHERE m.ts >= :since AND (:shops OR (c.thread_key NOT LIKE 'export:%' AND (c.is_shop = 0 OR c.app_pkg IN ('com.zing.zalo','com.facebook.orca','com.facebook.mlite')))) AND m.pkg NOT IN (:media)
        AND m.nkey NOT GLOB 'demo_*' AND m.pkg != 'com.wangzan101.mika'
        ORDER BY m.ts, m.id""")
    suspend fun brief(since: Long, shops: Boolean, media: Set<String>): List<com.inboxbrain.app.domain.BriefLine>

    @Query("SELECT COUNT(DISTINCT product_key) FROM shop_offers o JOIN conversations c ON c.id = o.conv_id JOIN messages m ON m.id = o.msg_id WHERE c.is_shop = 1 AND m.nkey NOT GLOB 'demo_*'")
    fun observeShopCategoryCount(): Flow<Int>

    @Query("""SELECT * FROM conversations c WHERE app_pkg IN (:packages)
        AND EXISTS(SELECT 1 FROM messages m JOIN sale_index s ON s.msg_id=m.id WHERE m.conv_id=c.id)
        ORDER BY last_ts DESC""")
    fun observeTelegramConversations(packages: Set<String>): Flow<List<Conversation>>

    @Query("SELECT * FROM conversations WHERE unread_count > 0 AND thread_key NOT LIKE 'export:%' AND (is_shop = 0 OR app_pkg IN ('com.zing.zalo','com.facebook.orca','com.facebook.mlite')) AND app_pkg NOT IN (:media) ORDER BY last_ts DESC")
    suspend fun unreadConversationsSnapshot(media: Set<String>): List<Conversation>

    @Query("SELECT * FROM (SELECT m.* FROM messages m JOIN sale_index s ON s.msg_id=m.id JOIN conversations c ON c.id=m.conv_id WHERE m.conv_id = :convId AND c.is_shop=1 ORDER BY m.ts DESC, m.id DESC LIMIT 500) ORDER BY ts ASC, id ASC")
    fun observeMessages(convId: Long): Flow<List<Message>>

    @Query("SELECT * FROM messages WHERE conv_id = :convId ORDER BY ts DESC, id DESC LIMIT :limit")
    suspend fun recentMessagesInConv(convId: Long, limit: Int): List<Message>

    @Query("SELECT * FROM messages ORDER BY ts DESC LIMIT :limit")
    suspend fun recentMessages(limit: Int): List<Message>

    @Query(
        "SELECT m.* FROM messages m " +
            "JOIN messages_fts f ON m.id = f.rowid " +
            "WHERE f.body_search MATCH :q ORDER BY m.ts DESC LIMIT 100"
    )
    suspend fun searchFts(q: String): List<Message>

    // Tim kiem bo sung theo ca ten hoi thoai, nguoi gui va chuoi con trong noi dung (khong bao gio miss!)
    @Query(
        "SELECT m.* FROM messages m " +
            "LEFT JOIN conversations c ON c.id = m.conv_id " +
            "WHERE m.body_search LIKE :pattern OR c.title_search LIKE :pattern OR LOWER(COALESCE(m.sender, '')) LIKE :pattern " +
            "ORDER BY m.ts DESC LIMIT 100"
    )
    suspend fun searchLike(pattern: String): List<Message>

    // --- SelfName ---
    @Query("SELECT * FROM self_names ORDER BY count DESC LIMIT 30")
    suspend fun selfCandidates(): List<SelfName>

    @Query("SELECT * FROM self_names WHERE pkg = :pkg AND name = :name LIMIT 1")
    suspend fun findSelf(pkg: String, name: String): SelfName?

    @Insert
    suspend fun insertSelf(s: SelfName): Long

    @Query("UPDATE self_names SET count = count + 1 WHERE id = :id")
    suspend fun bumpSelf(id: Long)

    @Query("DELETE FROM tasks WHERE conv_id = :convId")
    suspend fun deleteTasksInConv(convId: Long)

    // --- SeenApps (P2) ---
    @Query("SELECT * FROM seen_apps ORDER BY last_ts DESC LIMIT 200")
    fun observeSeenApps(): Flow<List<SeenApp>>

    @Query("SELECT * FROM seen_apps WHERE pkg = :pkg LIMIT 1")
    suspend fun findSeenApp(pkg: String): SeenApp?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSeenApp(a: SeenApp): Long

    @Query("UPDATE seen_apps SET label = :label, last_ts = :ts, noti_count = noti_count + 1 WHERE pkg = :pkg")
    suspend fun touchSeenApp(pkg: String, label: String, ts: Long)

    // --- ShopOffers (P2.5) ---
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertShopOffer(o: ShopOffer): Long

    // Apply newest-per-plan BEFORE sorting by price. An old sale must not hide today's quote.
    @Query("""
        SELECT o.*, c.thread_key AS source_key, m.nkey AS source_message FROM shop_offers o
        JOIN conversations c ON c.id = o.conv_id JOIN messages m ON m.id = o.msg_id
        JOIN sale_index s ON s.msg_id=m.id
        WHERE c.is_shop = 1 AND o.pkg IN (:packages) AND m.id <= :published AND m.nkey NOT GLOB 'demo_*' AND NOT EXISTS (
            SELECT 1 FROM shop_offers newer JOIN messages nm ON nm.id = newer.msg_id JOIN sale_index ns ON ns.msg_id=nm.id
            WHERE nm.id <= :published AND nm.nkey NOT GLOB 'demo_*' AND newer.conv_id = o.conv_id AND newer.product_key = o.product_key
            AND newer.plan_duration = o.plan_duration AND newer.unit_label = o.unit_label
            AND (newer.ts > o.ts OR (newer.ts = o.ts AND newer.id > o.id))
        )
    """)
    fun observeShopOffers(packages: Set<String>, published: Long): Flow<List<SourcedOffer>>

    @Query("UPDATE shop_offers SET shop_username = :username WHERE conv_id = :convId AND shop_username NOT LIKE 'https://%'")
    suspend fun updateOffersUsername(convId: Long, username: String)


    @Query("DELETE FROM shop_offers WHERE conv_id = :convId")
    suspend fun deleteOffersInConv(convId: Long)

    // --- Cleanup ---
    @Query("DELETE FROM tasks WHERE pkg IN (:pkgs)")
    suspend fun deleteTasksByPackages(pkgs: List<String>)

    @Query("DELETE FROM shop_offers WHERE pkg IN (:pkgs)")
    suspend fun deleteOffersByPackages(pkgs: List<String>)

    @Query("DELETE FROM drafts WHERE pkg IN (:pkgs)")
    suspend fun deleteDraftsByPackages(pkgs: List<String>)

    @Query("DELETE FROM messages WHERE pkg IN (:pkgs)")
    suspend fun deleteMessagesByPackages(pkgs: List<String>)

    @Query("DELETE FROM conversations WHERE app_pkg IN (:pkgs)")
    suspend fun deleteConversationsByPackages(pkgs: List<String>)

    @Query("SELECT DISTINCT app_pkg FROM conversations")
    suspend fun allStoredPackages(): List<String>

    // Xoa du lieu mau (nkey bat dau bang 'demo_')
    @Query("DELETE FROM tasks WHERE msg_id IN (SELECT id FROM messages WHERE nkey LIKE 'demo_%')")
    suspend fun deleteDemoTasks()

    @Query("DELETE FROM shop_offers WHERE msg_id IN (SELECT id FROM messages WHERE nkey LIKE 'demo_%')")
    suspend fun deleteDemoOffers()

    @Query("DELETE FROM drafts WHERE conv_id IN (SELECT DISTINCT conv_id FROM messages WHERE nkey LIKE 'demo_%')")
    suspend fun deleteDemoDrafts()

    @Query("DELETE FROM conversations WHERE id IN (SELECT DISTINCT conv_id FROM messages WHERE nkey LIKE 'demo_%')")
    suspend fun deleteDemoConvs()

    @Query("DELETE FROM messages WHERE nkey LIKE 'demo_%'")
    suspend fun deleteDemoMessages()
}
