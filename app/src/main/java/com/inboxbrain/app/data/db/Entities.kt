package com.inboxbrain.app.data.db

import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.FtsOptions
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "conversations",
    indices = [Index(value = ["app_pkg", "thread_key"], unique = true)]
)
data class Conversation(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val app_pkg: String,
    // hash(pkg + ten hoi thoai)
    val thread_key: String,
    val title: String,
    val last_ts: Long,
    val unread_count: Int = 0,
)

@Entity(
    tableName = "messages",
    indices = [
        Index(value = ["hash", "un", "ts"], unique = true, name = "idx_messages_dedupe"),
        Index(value = ["conv_id", "ts"]),
    ]
)
data class Message(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val conv_id: Long,
    val sender: String?,
    val body: String,
    val body_search: String,
    val ts: Long,
    val is_outgoing: Boolean = false,
    val needs_reply: Boolean = false,
    val collapsed: Boolean = false,
    val pkg: String,
    val nkey: String,
    val hash: String,
    val un: Long,
)

// FTS4 external content: rowid = messages.id
@Fts4(contentEntity = Message::class, tokenizer = FtsOptions.TOKENIZER_UNICODE61)
@Entity(tableName = "messages_fts")
data class MessageFts(
    val body_search: String,
)

// Ung vien "ten cua ban" tren moi app: collector ghi lai sender cua tin outgoing,
// man Cai dat hien danh sach de user xac nhan.
@Entity(
    tableName = "self_names",
    indices = [Index(value = ["pkg", "name"], unique = true)]
)
data class SelfName(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val pkg: String,
    val name: String,
    val count: Int = 1,
)
