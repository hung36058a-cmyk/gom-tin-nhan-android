package com.inboxbrain.app.domain

import com.inboxbrain.app.data.db.Conversation
import com.inboxbrain.app.data.db.TaskItem

data class AppUnreadCount(
    val pkg: String,
    val appName: String,
    val unreadMessages: Int,
    val unreadConvs: Int,
)

data class DigestSummary(
    val totalUnreadMessages: Int,
    val totalUnreadConvs: Int,
    val byApp: List<AppUnreadCount>,
    val replyTasks: List<TaskItem>,
    val actionTasks: List<TaskItem>,
    val headline: String,
    val notificationBody: String,
) {
    val isEmpty: Boolean
        get() = totalUnreadMessages == 0 && replyTasks.isEmpty() && actionTasks.isEmpty()
}

// Tao ban tom tat theo luat (khong can AI): dem tin chua doc theo app,
// liet ke tin hoi can tra loi va cac viec/han/tien/don vua boc duoc.
object DigestBuilder {

    fun build(
        unreadConvs: List<Conversation>,
        openTasks: List<TaskItem>,
        appNameOf: (String) -> String,
    ): DigestSummary {
        val totalUnread = unreadConvs.sumOf { it.unread_count }
        val byApp = unreadConvs
            .groupBy { it.app_pkg }
            .map { (pkg, list) ->
                AppUnreadCount(
                    pkg = pkg,
                    appName = appNameOf(pkg),
                    unreadMessages = list.sumOf { it.unread_count },
                    unreadConvs = list.size,
                )
            }
            .sortedByDescending { it.unreadMessages }

        val replyTasks = openTasks.filter { it.type == TaskType.REPLY }
        val actionTasks = openTasks.filter { it.type != TaskType.REPLY }

        val headline = buildHeadline(totalUnread, byApp, replyTasks.size, actionTasks.size)
        val body = buildNotificationBody(byApp, replyTasks, actionTasks, appNameOf)

        return DigestSummary(
            totalUnreadMessages = totalUnread,
            totalUnreadConvs = unreadConvs.size,
            byApp = byApp,
            replyTasks = replyTasks,
            actionTasks = actionTasks,
            headline = headline,
            notificationBody = body,
        )
    }

    private fun buildHeadline(
        totalUnread: Int,
        byApp: List<AppUnreadCount>,
        replyCount: Int,
        actionCount: Int,
    ): String {
        if (totalUnread == 0 && replyCount == 0 && actionCount == 0) {
            return "Sạch sẽ — chưa có tin chưa đọc hay việc mới"
        }
        val parts = mutableListOf<String>()
        if (totalUnread > 0) {
            val topApps = byApp.take(3).joinToString(", ") { "${it.appName} ${it.unreadMessages}" }
            parts += if (topApps.isNotEmpty()) "$totalUnread tin chưa đọc ($topApps)" else "$totalUnread tin chưa đọc"
        }
        if (actionCount > 0) parts += "$actionCount việc/đơn/lịch"
        if (replyCount > 0) parts += "$replyCount tin cần trả lời"
        return parts.joinToString(" · ")
    }

    private fun buildNotificationBody(
        byApp: List<AppUnreadCount>,
        replyTasks: List<TaskItem>,
        actionTasks: List<TaskItem>,
        appNameOf: (String) -> String,
    ): String {
        val lines = mutableListOf<String>()
        if (byApp.isNotEmpty()) {
            lines += "Chưa đọc: " + byApp.joinToString(", ") { "${it.appName} (${it.unreadMessages})" }
        }
        if (actionTasks.isNotEmpty()) {
            lines += "Việc nổi bật:"
            actionTasks.take(3).forEach { t ->
                lines += "• ${TaskType.badge(t.type)} [${appNameOf(t.pkg)}] ${t.conv_title}: ${t.highlight}"
            }
        }
        if (replyTasks.isNotEmpty()) {
            lines += "Chờ bạn trả lời:"
            replyTasks.take(3).forEach { t ->
                lines += "• 💬 [${appNameOf(t.pkg)}] ${t.conv_title}: ${t.highlight}"
            }
        }
        if (lines.isEmpty()) {
            return "Không có tin nhắn chưa đọc hay việc tồn đọng mới."
        }
        return lines.joinToString("\n")
    }
}
