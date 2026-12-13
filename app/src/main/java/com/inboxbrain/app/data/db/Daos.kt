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

data class SourcedOffer(@Embedded val offer: ShopOffer, val source_key: String, val source_message: String)

@Dao
interface InboxDao {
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

    // IGNORE: insert trung (onNotificationPosted ban lai / backfill) -> tra -1, khong tinh unread
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMessage(m: Message): Long

    // Hop thu ca nhan: bo correlated subquery messages (dung thang last_preview + 1 GROUP BY tasks nhanh hon 10x)
    @Query(
        "SELECT c.*, c.last_preview AS preview, COALESCE(t.cnt, 0) AS open_tasks " +
            "FROM conversations c " +
            "LEFT JOIN (SELECT conv_id, COUNT(*) AS cnt FROM tasks WHERE status = 0 GROUP BY conv_id) t " +
            "ON t.conv_id = c.id " +
            "WHERE c.is_shop = 0 AND c.app_pkg NOT IN (:media) AND c.thread_key NOT LIKE 'export:%' ORDER BY c.last_ts DESC LIMIT 200"
    )
    fun observeConversations(media: Set<String>): Flow<List<ConvRow>>

    @Query("SELECT COUNT(*) FROM tasks WHERE status = 0 AND pkg NOT IN (:media)")
    fun observeOpenTaskCount(media: Set<String>): Flow<Int>

    @Query("SELECT COUNT(*) FROM drafts WHERE status = 0")
    fun observePendingDraftCount(): Flow<Int>

    @Query("SELECT COUNT(DISTINCT product_key) FROM shop_offers o JOIN conversations c ON c.id = o.conv_id JOIN messages m ON m.id = o.msg_id WHERE c.is_shop = 1 AND m.nkey NOT GLOB 'demo_*'")
    fun observeShopCategoryCount(): Flow<Int>

    @Query("SELECT * FROM conversations WHERE app_pkg IN ('com.zing.zalo','shop.web') OR app_pkg LIKE '%telegram%' OR app_pkg LIKE '%gram%' OR app_pkg LIKE '%nekox%' ORDER BY last_ts DESC")
    fun observeTelegramConversations(): Flow<List<Conversation>>

    @Query("SELECT * FROM conversations WHERE unread_count > 0 AND is_shop = 0 AND app_pkg NOT IN (:media) ORDER BY last_ts DESC LIMIT 100")
    suspend fun unreadConversationsSnapshot(media: Set<String>): List<Conversation>

    @Query("SELECT * FROM (SELECT * FROM messages WHERE conv_id = :convId ORDER BY ts DESC, id DESC LIMIT 500) ORDER BY ts ASC, id ASC")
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

    // --- Tasks (P2) ---
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTask(t: TaskItem): Long

    @Query("SELECT * FROM tasks WHERE status = 0 AND pkg NOT IN (:media) ORDER BY ts DESC LIMIT 300")
    fun observeOpenTasks(media: Set<String>): Flow<List<TaskItem>>

    @Query("SELECT * FROM tasks WHERE status != 2 AND pkg NOT IN (:media) ORDER BY status ASC, ts DESC LIMIT 300")
    fun observeVisibleTasks(media: Set<String>): Flow<List<TaskItem>>

    @Query("SELECT * FROM tasks WHERE conv_id = :convId AND status = 0 ORDER BY ts DESC")
    fun observeConvOpenTasks(convId: Long): Flow<List<TaskItem>>

    @Query("SELECT * FROM tasks WHERE status = 0 AND pkg NOT IN (:media) ORDER BY ts DESC LIMIT 100")
    suspend fun openTasksSnapshot(media: Set<String>): List<TaskItem>

    @Query("SELECT * FROM tasks WHERE conv_id = :convId AND type = 'REPLY' AND status = 0 LIMIT 1")
    suspend fun findOpenReplyTask(convId: Long): TaskItem?

    @Query(
        "UPDATE tasks SET msg_id = :msgId, sender = :sender, highlight = :highlight, " +
            "snippet = :snippet, ts = :ts WHERE id = :id"
    )
    suspend fun updateTask(id: Long, msgId: Long, sender: String?, highlight: String, snippet: String, ts: Long)

    @Query("UPDATE tasks SET status = :status WHERE id = :id")
    suspend fun setTaskStatus(id: Long, status: Int)

    @Query("UPDATE tasks SET status = 1 WHERE conv_id = :convId AND type = 'REPLY' AND status = 0")
    suspend fun resolveReplyTasksInConv(convId: Long)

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
        WHERE c.is_shop = 1 AND m.nkey NOT GLOB 'demo_*' AND NOT EXISTS (
            SELECT 1 FROM shop_offers newer JOIN messages nm ON nm.id = newer.msg_id
            WHERE nm.nkey NOT GLOB 'demo_*' AND newer.conv_id = o.conv_id AND newer.product_key = o.product_key
            AND newer.plan_duration = o.plan_duration AND newer.unit_label = o.unit_label
            AND (newer.ts > o.ts OR (newer.ts = o.ts AND newer.id > o.id))
        )
    """)
    fun observeShopOffers(): Flow<List<SourcedOffer>>

    @Query("UPDATE shop_offers SET shop_username = :username WHERE conv_id = :convId AND shop_username NOT LIKE 'https://%'")
    suspend fun updateOffersUsername(convId: Long, username: String)

    @Query("DELETE FROM shop_offers WHERE conv_id = :convId")
    suspend fun deleteOffersInConv(convId: Long)

    // --- Drafts (P3 Approval Queue) ---
    @Insert
    suspend fun insertDraft(d: DraftReply): Long

    @Query("SELECT * FROM drafts WHERE status = 0 ORDER BY ts DESC LIMIT 100")
    fun observePendingDrafts(): Flow<List<DraftReply>>

    @Query("SELECT * FROM drafts WHERE status != 2 ORDER BY status ASC, ts DESC LIMIT 150")
    fun observeVisibleDrafts(): Flow<List<DraftReply>>

    @Query("UPDATE drafts SET draft_text = :text WHERE id = :id")
    suspend fun updateDraftText(id: Long, text: String)

    @Query("UPDATE drafts SET status = :status WHERE id = :id")
    suspend fun setDraftStatus(id: Long, status: Int)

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
