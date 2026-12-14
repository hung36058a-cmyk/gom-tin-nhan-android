package com.inboxbrain.app.collector

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.inboxbrain.app.core.AppFilter
import com.inboxbrain.app.core.Folding
import com.inboxbrain.app.core.Graph
import com.inboxbrain.app.core.NotiDiag
import com.inboxbrain.app.core.Prefs
import com.inboxbrain.app.domain.ShopPriceParser
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference

class NotiCollectorService : NotificationListenerService() {

    // Accessed on the main thread by the listener callbacks and Settings.
    private val snapshots = mutableMapOf<String, List<Extracted>>()

    companion object {
        fun rescanChats(): Int? {
            val svc = instanceRef?.get() ?: return null
            val current = runCatching { svc.activeNotifications }.getOrNull() ?: return null
            val chats = current.filter { MessageFilter.isGroupChatApp(it.packageName) &&
                Prefs.isAppEnabled(svc, it.packageName) }
            chats.forEach { svc.handle(it) }
            return chats.size
        }

        @Volatile
        private var instanceRef: WeakReference<NotiCollectorService>? = null

        fun tryRequestRebind(ctx: Context) {
            try {
                requestRebind(ComponentName(ctx, NotiCollectorService::class.java))
            } catch (_: Throwable) {}
        }

        // Don sach cac thong bao chua doc tren thanh trang thai Android khi user bam "Doc het"
        // (khong dung vao thong bao he thong, nhac dang phat, USB, bao thuc).
        fun clearUnreadStatusBarNotifications(ctx: Context): Int {
            val svc = instanceRef?.get() ?: return 0
            var cleared = 0
            try {
                val active = svc.activeNotifications ?: return 0
                for (sbn in active) {
                    val pkg = sbn.packageName
                    if (pkg == ctx.packageName) continue
                    if (sbn.isOngoing) continue
                    if (AppFilter.isSystemNoise(ctx.packageName, pkg)) continue
                    if (!Prefs.isAppEnabled(ctx, pkg) || !sbn.isClearable) continue
                    try {
                        if (Extractor.extract(ctx.packageName, sbn).isEmpty()) continue
                        svc.cancelNotification(sbn.key)
                        cleared++
                    } catch (_: Throwable) {}
                }
            } catch (_: Throwable) {}
            return cleared
        }
    }

    override fun onListenerConnected() {
        instanceRef = WeakReference(this)
        val active = try { activeNotifications?.toList().orEmpty() } catch (_: Exception) { emptyList() }
        snapshots.clear()
        NotiDiag.onConnected(active.size)
        // backfill: dedupe bang hash chan trung
        active.forEach { handle(it) }
    }

    override fun onListenerDisconnected() {
        instanceRef = null
        NotiDiag.onDisconnected()
        requestRebind(ComponentName(this, NotiCollectorService::class.java))
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        snapshots.remove(sbn.key)
    }

    override fun onDestroy() {
        if (instanceRef?.get() === this) instanceRef = null
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        instanceRef = WeakReference(this)
        NotiDiag.onRawReceived()
        handle(sbn)
    }

    private fun handle(sbn: StatusBarNotification) {
        val pkg = sbn.packageName
        if (pkg == packageName) return
        if (AppFilter.isSystemNoise(packageName, pkg)) return
        val chat = MessageFilter.isGroupChatApp(pkg)
        if (sbn.isOngoing && !chat) return

        val isGroupSummary = (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0
        val shopSource = ShopPriceParser.isShopSource(pkg)

        val postTime = sbn.postTime
        val enabled = Prefs.isAppEnabled(this, pkg)

        if (!enabled) {
            Graph.ingestScope.launch {
                val appLabel = Graph.appName(pkg)
                NotiDiag.logEvent("⊘ $appLabel ($pkg) đang tắt trong bộ lọc")
                Graph.warmUp()
                Graph.repo.recordSeenApp(pkg, appLabel, postTime)
            }
            return
        }

        val knownSelf = Prefs.selfName(this, pkg)
        val extracted = try {
            Extractor.extract(packageName, sbn, knownSelf)
        } catch (e: Exception) {
            NotiDiag.logError("Extractor ($pkg): ${e.message}")
            return
        }
        if (extracted.isEmpty()) {
            if (!isGroupSummary) NotiDiag.logEvent("⊘ $pkg không có chữ để gom")
            return
        }

        val items = if (chat) {
            val rows = if (isGroupSummary) {
                val children = runCatching { activeNotifications }.getOrNull().orEmpty()
                    .filter { it.packageName == pkg && it.groupKey == sbn.groupKey &&
                        (it.notification.flags and Notification.FLAG_GROUP_SUMMARY) == 0 }
                    .flatMap { child ->
                        runCatching { Extractor.extract(packageName, child, knownSelf) }.getOrDefault(emptyList())
                    }
                GroupMessages.uncovered(extracted, children)
            } else extracted
            val previous = snapshots.put(sbn.key, rows).orEmpty()
            val extras = sbn.notification.extras
            val stacked = extras?.containsKey(Notification.EXTRA_TEXT_LINES) == true ||
                (isGroupSummary && extras?.containsKey(Notification.EXTRA_MESSAGES) != true && rows.size > 1)
            if (stacked) GroupMessages.fresh(rows, previous) else rows
        } else extracted
        if (items.isEmpty()) return

        try {
            if (!isGroupSummary) items.firstOrNull()?.let { first ->
                val normTitle = ThreadNormalizer.normalizeTitle(first.title, first.pkg)
                val tk = ThreadNormalizer.threadKey(first.pkg, normTitle)
                NotificationActionCache.put(tk, sbn.notification, postTime)
            }
        } catch (_: Throwable) {}

        Graph.ingestScope.launch {
            val appLabel = Graph.appName(pkg)
            try {
                Graph.warmUp()
                Graph.repo.recordSeenApp(pkg, appLabel, postTime)
                val occurrences = mutableMapOf<Extracted, Long>()
                for (e in items) {
                    // Dedupe theo (pkg + tieu de da chuan hoa + noi dung) -> tranh trung giua thong bao con va summary
                    val normTitle = ThreadNormalizer.normalizeTitle(e.title, e.pkg)
                    val h = Folding.sha256("${e.pkg}|${Folding.fold(normTitle)}|${e.body}")
                    val occurrence = if (chat) occurrences.getOrDefault(e, 0L) else 0L
                    occurrences[e] = occurrence + 1L
                    Graph.repo.ingest(e, sbn.key, occurrence, h)
                }
                if (shopSource && !isGroupSummary && sbn.isClearable &&
                    TelegramDismissal.shouldHide(pkg, items, Prefs.hiddenTelegramChats(this@NotiCollectorService))
                ) {
                    try {
                        // Telegram can reuse a notification key while the database is busy.
                        val current = getActiveNotifications(arrayOf(sbn.key))?.singleOrNull()
                        if (current != null && current.postTime == postTime && current.isClearable &&
                            current.packageName == pkg && !current.isOngoing &&
                            (current.notification.flags and Notification.FLAG_GROUP_SUMMARY) == 0 &&
                            Extractor.extract(packageName, current, knownSelf) == items
                        ) cancelNotification(sbn.key)
                    } catch (e: Exception) {
                        NotiDiag.logError("Đã lưu nhưng không ẩn được thông báo $appLabel: ${e.message}")
                    }
                }
                NotiDiag.logEvent("✓ $appLabel · Đã xử lý ${items.size} dòng", saved = true)
            } catch (t: Throwable) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { snapshots.remove(sbn.key) }
                NotiDiag.logError("Ingest ($appLabel): ${t.stackTraceToString()}")
            }
        }
    }
}
