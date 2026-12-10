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
)

@Dao
interface InboxDao {
    @Query("SELECT id FROM conversations WHERE app_pkg = :pkg AND thread_key = :tk LIMIT 1")
    suspend fun findConv(pkg: String, tk: String): Long?

    @Insert
    suspend fun insertConversation(c: Conversation): Long

    @Query(
        "UPDATE conversations SET last_ts = :ts, " +
            "title = CASE WHEN :title = '' THEN title ELSE :title END " +
            "WHERE id = :id"
    )
    suspend fun touchConv(id: Long, title: String, ts: Long)

    @Query("UPDATE conversations SET unread_count = unread_count + 1 WHERE id = :id")
    suspend fun bumpUnread(id: Long)

    // IGNORE: insert trung (onNotificationPosted ban lai / backfill) -> tra -1, khong tinh unread
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMessage(m: Message): Long

    @Query(
        "SELECT c.*, (SELECT body FROM messages m WHERE m.conv_id = c.id " +
            "ORDER BY m.ts DESC LIMIT 1) AS preview " +
            "FROM conversations c ORDER BY c.last_ts DESC LIMIT 200"
    )
    fun observeConversations(): Flow<List<ConvRow>>

    @Query(
        "SELECT m.* FROM messages m " +
            "JOIN messages_fts f ON m.id = f.rowid " +
            "WHERE f.body_search MATCH :q ORDER BY m.ts DESC LIMIT 100"
    )
    suspend fun search(q: String): List<Message>

    @Query("SELECT * FROM self_names ORDER BY count DESC LIMIT 30")
    suspend fun selfCandidates(): List<SelfName>

    @Query("SELECT * FROM self_names WHERE pkg = :pkg AND name = :name LIMIT 1")
    suspend fun findSelf(pkg: String, name: String): SelfName?

    @Insert
    suspend fun insertSelf(s: SelfName): Long

    @Query("UPDATE self_names SET count = count + 1 WHERE id = :id")
    suspend fun bumpSelf(id: Long)
}
