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
    // hash(pkg + ten hoi thoai da chuan hoa)
    val thread_key: String,
    val title: String,
    val title_search: String = "",
    val last_preview: String = "",
    val last_ts: Long,
    val unread_count: Int = 0,
    // P2.5: danh dau hoi thoai la shop/bot bao gia Telegram de tach khoi hop thu ca nhan
    val is_shop: Boolean = false,
    val shop_username: String = "",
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

// P2: viec can lam boc ra tu tin nhan bang regex / luat (deadline, tien, dia chi, don hang, hoi can tra loi)
@Entity(
    tableName = "tasks",
    indices = [
        Index(value = ["msg_id", "type"], unique = true),
        Index(value = ["conv_id", "status"]),
        Index(value = ["status", "ts"]),
    ]
)
data class TaskItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val conv_id: Long,
    val msg_id: Long,
    val pkg: String,
    val conv_title: String,
    val sender: String?,
    // DEADLINE | MONEY | ADDRESS | ORDER | REPLY
    val type: String,
    val highlight: String,
    val snippet: String,
    val ts: Long,
    // 0 = OPEN, 1 = DONE, 2 = DISMISSED
    val status: Int = 0,
)

// P2: danh sach cac app tung ban thong bao tren may, de user bat/tat tu do trong Cai dat
@Entity(tableName = "seen_apps")
data class SeenApp(
    @PrimaryKey val pkg: String,
    val label: String,
    val last_ts: Long,
    val noti_count: Int = 1,
)

// P2.5: bao gia san pham / acc / API / SaaS tu cac shop Telegram (co tinh don gia de so sanh)
@Entity(
    tableName = "shop_offers",
    indices = [
        Index(value = ["msg_id", "product_key", "price_vnd"], unique = true),
        Index(value = ["product_key", "unit_price_vnd"]),
        Index(value = ["conv_id", "ts"]),
    ]
)
data class ShopOffer(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val conv_id: Long,
    val msg_id: Long,
    val pkg: String,
    val shop_name: String,
    val shop_username: String,
    val product_name: String,
    val product_key: String,
    val plan_duration: String,
    val price_vnd: Long,
    val price_display: String,
    val unit_qty: Double = 1.0,
    val unit_label: String = "gói",
    val unit_price_vnd: Long = 0L,
    val unit_price_display: String = "",
    val stock_status: String,
    val raw_line: String,
    val ts: Long,
)

// P3: hang cho duyet nhap tra loi (AI Gemma-3-1B hoac Nhap nhanh — KHONG BAO GIO tu gui)
@Entity(
    tableName = "drafts",
    indices = [
        Index(value = ["status", "ts"]),
        Index(value = ["conv_id", "status"]),
    ]
)
data class DraftReply(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val conv_id: Long,
    val pkg: String,
    val conv_title: String,
    val thread_key: String,
    val context_preview: String,
    val draft_text: String,
    val engine_label: String,
    val tone_label: String,
    // 0 = PENDING, 1 = APPROVED/SENT, 2 = DISCARDED
    val status: Int = 0,
    val ts: Long,
)

/** Only these messages are visible in Shop. Original records remain untouched on upgrade. */
@Entity(tableName = "sale_index")
data class SaleIndex(@PrimaryKey val msg_id: Long, val kind: String)

@Entity(tableName = "blocked_sources", primaryKeys = ["platform", "name"])
data class BlockedSource(val platform: String, val name: String)
