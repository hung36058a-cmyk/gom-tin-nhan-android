package com.inboxbrain.app.data

import androidx.room.withTransaction
import com.inboxbrain.app.collector.Extracted
import com.inboxbrain.app.core.Folding
import com.inboxbrain.app.data.db.Conversation
import com.inboxbrain.app.data.db.InboxDb
import com.inboxbrain.app.data.db.Message

class Repo(private val db: InboxDb) {
    private val dao get() = db.inboxDao()

    suspend fun ingest(e: Extracted, nkey: String, un: Long, msgHash: String) {
        db.withTransaction {
            val tk = Folding.sha256(e.pkg + "|" + (e.title ?: "").lowercase())
            val convId = dao.findConv(e.pkg, tk)
                ?: dao.insertConversation(
                    Conversation(
                        app_pkg = e.pkg,
                        thread_key = tk,
                        title = e.title ?: e.pkg,
                        last_ts = e.ts,
                    )
                )
            dao.touchConv(convId, e.title ?: "", e.ts)
            val inserted = dao.insertMessage(
                Message(
                    conv_id = convId,
                    sender = e.sender,
                    body = e.body,
                    body_search = Folding.fold(e.body),
                    ts = e.ts,
                    is_outgoing = e.isOutgoing,
                    collapsed = e.collapsed,
                    pkg = e.pkg,
                    nkey = nkey,
                    hash = msgHash,
                    un = un,
                )
            )
            // chi dem unread khi thuc su insert moi (khong phai dedupe hit)
            if (inserted != -1L && !e.isOutgoing) dao.bumpUnread(convId)
        }
    }

    fun observeConversations() = dao.observeConversations()

    suspend fun search(raw: String) = dao.search(Folding.toFtsQuery(raw))
}
