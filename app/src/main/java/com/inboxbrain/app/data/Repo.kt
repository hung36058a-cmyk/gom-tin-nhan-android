package com.inboxbrain.app.data

import android.content.Context
import androidx.room.withTransaction
import com.inboxbrain.app.collector.Extracted
import com.inboxbrain.app.collector.ThreadNormalizer
import com.inboxbrain.app.core.Folding
import com.inboxbrain.app.core.Graph
import com.inboxbrain.app.core.Prefs
import com.inboxbrain.app.data.db.Conversation
import com.inboxbrain.app.data.db.InboxDb
import com.inboxbrain.app.data.db.Message
import com.inboxbrain.app.data.db.SeenApp
import com.inboxbrain.app.data.db.SelfName
import com.inboxbrain.app.data.db.TaskItem
import com.inboxbrain.app.domain.DigestBuilder
import com.inboxbrain.app.domain.DigestSummary
import com.inboxbrain.app.domain.ExtractedRule
import com.inboxbrain.app.domain.RuleExtractor
import com.inboxbrain.app.domain.TaskType

class Repo(private val db: InboxDb) {
    private val dao get() = db.inboxDao()

    suspend fun ingest(e: Extracted, nkey: String, un: Long, msgHash: String) {
        val normTitle = ThreadNormalizer.normalizeTitle(e.title, e.pkg)
        val tk = ThreadNormalizer.threadKey(e.pkg, normTitle)
        val rules = RuleExtractor.extract(e.body, e.isOutgoing, e.collapsed)
        val needsReply = rules.any { it.type == TaskType.REPLY }

        db.withTransaction {
            val convId = dao.findConv(e.pkg, tk)
                ?: dao.insertConversation(
                    Conversation(
                        app_pkg = e.pkg,
                        thread_key = tk,
                        title = normTitle,
                        last_ts = e.ts,
                    )
                )
            dao.touchConv(convId, normTitle, e.ts)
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
            // chi dem unread & boc viec khi thuc su insert moi (khong phai dedupe hit)
            if (inserted != -1L) {
                if (e.isOutgoing) {
                    dao.resolveReplyTasksInConv(convId)
                } else {
                    dao.bumpUnread(convId)
                }
                saveRulesLocked(convId, inserted, e.pkg, normTitle, e.sender, e.body, e.ts, rules)
            }
            // tin cua chinh user -> ghi ung vien ten hien thi de man Cai dat xac nhan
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

    suspend fun rescanRecentMessages(limit: Int = 300): Int {
        val msgs = dao.recentMessages(limit).reversed()
        var added = 0
        db.withTransaction {
            val convCache = mutableMapOf<Long, Conversation?>()
            for (m in msgs) {
                val conv = convCache.getOrPut(m.conv_id) { dao.getConversation(m.conv_id) } ?: continue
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
            dao.deleteMessagesByPackages(disabled)
            dao.deleteConversationsByPackages(disabled)
        }
        return disabled.size
    }

    suspend fun buildDigest(): DigestSummary {
        val unread = dao.unreadConversationsSnapshot()
        val tasks = dao.openTasksSnapshot()
        return DigestBuilder.build(unread, tasks) { pkg -> Graph.appName(pkg) }
    }

    suspend fun getConversation(id: Long) = dao.getConversation(id)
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
