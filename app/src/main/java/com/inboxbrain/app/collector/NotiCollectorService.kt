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

    companion object {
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
        NotiDiag.onConnected(active.size)
        // backfill: dedupe bang hash chan trung
        active.forEach { handle(it) }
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

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        instanceRef = WeakReference(this)
        NotiDiag.onRawReceived()
        handle(sbn)
    }

    private fun handle(sbn: StatusBarNotification) {
        val pkg = sbn.packageName
        if (pkg == packageName) return
        if (AppFilter.isSystemNoise(packageName, pkg)) return
        if (sbn.isOngoing) return

        val isGroupSummary = (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0
        val shopSource = ShopPriceParser.isShopSource(pkg)
        if (isGroupSummary && !ShopPriceParser.isShopSource(pkg)) return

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
        val items = try {
            Extractor.extract(packageName, sbn, knownSelf)
        } catch (e: Exception) {
            NotiDiag.logError("Extractor ($pkg): ${e.message}")
            return
        }
        if (items.isEmpty()) {
            if (!isGroupSummary) NotiDiag.logEvent("⊘ $pkg không có chữ để gom")
            return
        }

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
                for (e in items) {
                    // Dedupe theo (pkg + tieu de da chuan hoa + noi dung) -> tranh trung giua thong bao con va summary
                    val normTitle = ThreadNormalizer.normalizeTitle(e.title, e.pkg)
                    val h = Folding.sha256("${e.pkg}|${Folding.fold(normTitle)}|${e.body}")
                    Graph.repo.ingest(e, sbn.key, 0L, h)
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
                val titlePreview = items.first().title.orEmpty().take(28)
                NotiDiag.logEvent("✓ $appLabel · $titlePreview (+${items.size})", saved = true)
            } catch (t: Throwable) {
                NotiDiag.logError("Ingest ($appLabel): ${t.stackTraceToString()}")
            }
        }
    }
}
