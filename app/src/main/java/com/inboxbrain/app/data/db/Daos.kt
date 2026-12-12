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

@Dao
interface InboxDao {
    @Query("SELECT id FROM conversations WHERE app_pkg = :pkg AND thread_key = :tk LIMIT 1")
    suspend fun findConv(pkg: String, tk: String): Long?

    @Query("SELECT * FROM conversations WHERE id = :id LIMIT 1")
    suspend fun getConversation(id: Long): Conversation?

    @Insert
    suspend fun insertConversation(c: Conversation): Long

    @Query(
        "UPDATE conversations SET last_ts = CASE WHEN :ts > last_ts THEN :ts ELSE last_ts END, " +
            "title = CASE WHEN :title = '' THEN title ELSE :title END " +
            "WHERE id = :id"
    )
    suspend fun touchConv(id: Long, title: String, ts: Long)

    @Query("UPDATE conversations SET unread_count = unread_count + 1 WHERE id = :id")
    suspend fun bumpUnread(id: Long)

    @Query("UPDATE conversations SET unread_count = 0 WHERE id = :id")
    suspend fun markConvRead(id: Long)

    @Query("UPDATE conversations SET unread_count = 0 WHERE is_shop = 0")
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

    // Hop thu ca nhan: mac dinh an cac shop bao gia Telegram sang tab San gia cho gon
    @Query(
        "SELECT c.*, " +
            "(SELECT body FROM messages m WHERE m.conv_id = c.id ORDER BY m.ts DESC, m.id DESC LIMIT 1) AS preview, " +
            "(SELECT COUNT(*) FROM tasks t WHERE t.conv_id = c.id AND t.status = 0) AS open_tasks " +
            "FROM conversations c WHERE c.is_shop = 0 ORDER BY c.last_ts DESC LIMIT 250"
    )
    fun observeConversations(): Flow<List<ConvRow>>

    @Query("SELECT * FROM conversations WHERE unread_count > 0 AND is_shop = 0 ORDER BY last_ts DESC LIMIT 100")
    suspend fun unreadConversationsSnapshot(): List<Conversation>

    @Query("SELECT * FROM messages WHERE conv_id = :convId ORDER BY ts ASC, id ASC LIMIT 500")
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
    suspend fun search(q: String): List<Message>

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

    @Query("SELECT * FROM tasks WHERE status = 0 ORDER BY ts DESC LIMIT 300")
    fun observeOpenTasks(): Flow<List<TaskItem>>

    @Query("SELECT * FROM tasks WHERE status != 2 ORDER BY status ASC, ts DESC LIMIT 300")
    fun observeVisibleTasks(): Flow<List<TaskItem>>

    @Query("SELECT * FROM tasks WHERE conv_id = :convId AND status = 0 ORDER BY ts DESC")
    fun observeConvOpenTasks(convId: Long): Flow<List<TaskItem>>

    @Query("SELECT * FROM tasks WHERE status = 0 ORDER BY ts DESC LIMIT 100")
    suspend fun openTasksSnapshot(): List<TaskItem>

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

    @Query("SELECT * FROM shop_offers ORDER BY unit_price_vnd ASC, price_vnd ASC, ts DESC LIMIT 400")
    fun observeShopOffers(): Flow<List<ShopOffer>>

    @Query("UPDATE shop_offers SET shop_username = :username WHERE conv_id = :convId")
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
