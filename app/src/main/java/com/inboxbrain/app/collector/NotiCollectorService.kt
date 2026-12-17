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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import com.inboxbrain.app.domain.ShopLinks
import com.inboxbrain.app.work.ShopSync
import java.lang.ref.WeakReference

class NotiCollectorService : NotificationListenerService() {

    companion object {
        // Reconcile still-visible notifications, including after a listener reconnect.
        suspend fun scanActive(): Int? {
            val svc = instanceRef?.get() ?: return null
            val current = runCatching { svc.activeNotifications }.getOrNull() ?: return null
            val chats = current.filter { Prefs.isAppEnabled(svc, it.packageName) }
            for (sbn in chats) svc.handle(sbn, chats)
            return chats.size
        }

        @Volatile
        private var instanceRef: WeakReference<NotiCollectorService>? = null

        fun tryRequestRebind(ctx: Context) {
            try {
                requestRebind(ComponentName(ctx, NotiCollectorService::class.java))
            } catch (_: Throwable) {}
        }

        // Retained for the old screen's binary/source compatibility. Never clear unrelated notifications.
        fun clearUnreadStatusBarNotifications(ctx: Context): Int = 0
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName != ShopLinks.ZALO || !ShopSync.enabled() ||
            !Prefs.isAppEnabled(this, sbn.packageName)) return
        val active = if (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0)
            runCatching { activeNotifications.filter { it.packageName == ShopLinks.ZALO } }.getOrDefault(emptyList())
            else emptyList()
        Graph.ingestScope.launch {
            Graph.warmUp()
            ShopSync.initSnapshot()
            handle(sbn, active)
        }
    }

    override fun onListenerConnected() {
        instanceRef = WeakReference(this)
        NotiDiag.onConnected(0)
    }

    override fun onListenerDisconnected() {
        instanceRef = null
        NotiDiag.onDisconnected()
        requestRebind(ComponentName(this, NotiCollectorService::class.java))
    }

    override fun onDestroy() {
        if (instanceRef?.get() === this) instanceRef = null
        super.onDestroy()
    }

    private suspend fun handle(sbn: StatusBarNotification, active: List<StatusBarNotification>) {
        val pkg = sbn.packageName
        if (!Prefs.isAppEnabled(this, pkg)) return
        if (AppFilter.isSystemNoise(packageName, pkg)) return
        val chat = MessageFilter.isGroupChatApp(pkg)
        if (sbn.isOngoing && !chat) return

        val isGroupSummary = (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0
        val shopSource = ShopPriceParser.isShopSource(pkg)

        val postTime = sbn.postTime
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

        val items = if (isGroupSummary) {
            val children = active.filter { it.packageName == pkg && it.groupKey == sbn.groupKey &&
                (it.notification.flags and Notification.FLAG_GROUP_SUMMARY) == 0 }
                .flatMap { child ->
                    runCatching { Extractor.extract(packageName, child, knownSelf) }.getOrDefault(emptyList())
                }
            GroupMessages.uncovered(extracted, children)
        } else extracted
        if (items.isEmpty()) return

        val appLabel = Graph.appName(pkg)
        try {
            var saved = 0
            val occurrences = mutableMapOf<Extracted, Long>()
            for (e in items) {
                // Dedupe theo (pkg + tieu de da chuan hoa + noi dung) -> tranh trung giua thong bao con va summary
                val normTitle = ThreadNormalizer.normalizeTitle(e.title, e.pkg)
                val h = Folding.sha256("${e.pkg}|${Folding.fold(normTitle)}|${e.body}")
                val occurrence = if (chat) occurrences.getOrDefault(e, 0L) else 0L
                occurrences[e] = occurrence + 1L
                if (Graph.repo.ingest(e, sbn.key, occurrence, h)) {
                    saved++
                    if (!isGroupSummary) NotificationActionCache.put(
                        ThreadNormalizer.threadKey(pkg, normTitle), sbn.notification, postTime)
                }
            }
            if (saved == 0) return
            if (saved == extracted.size && shopSource && !isGroupSummary && sbn.isClearable &&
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
            NotiDiag.logEvent("✓ $appLabel · Đã lưu $saved tin bán hàng", saved = true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            NotiDiag.logError("Lỗi lưu $appLabel · ${e.javaClass.simpleName}")
        }
    }
}
