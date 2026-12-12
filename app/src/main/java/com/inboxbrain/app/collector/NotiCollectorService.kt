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
import kotlinx.coroutines.launch

class NotiCollectorService : NotificationListenerService() {

    companion object {
        fun tryRequestRebind(ctx: Context) {
            try {
                requestRebind(ComponentName(ctx, NotiCollectorService::class.java))
            } catch (_: Throwable) {}
        }
    }

    override fun onListenerConnected() {
        val active = try { activeNotifications?.toList().orEmpty() } catch (_: Exception) { emptyList() }
        NotiDiag.onConnected(active.size)
        // backfill: dedupe bang hash chan trung
        active.forEach { handle(it) }
    }

    override fun onListenerDisconnected() {
        NotiDiag.onDisconnected()
        requestRebind(ComponentName(this, NotiCollectorService::class.java))
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        NotiDiag.onRawReceived()
        handle(sbn)
    }

    private fun handle(sbn: StatusBarNotification) {
        val pkg = sbn.packageName
        if (pkg == packageName) return
        if (AppFilter.isSystemNoise(packageName, pkg)) return
        if (sbn.isOngoing) return
        if (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return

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
            NotiDiag.logEvent("⊘ $pkg không có chữ để gom")
            return
        }

        try {
            items.firstOrNull()?.let { first ->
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
                    val h = Folding.sha256(e.pkg + "|" + sbn.key + "|" + e.body)
                    Graph.repo.ingest(e, sbn.key, 0L, h)
                }
                val titlePreview = items.first().title.orEmpty().take(28)
                NotiDiag.logEvent("✓ $appLabel · $titlePreview (+${items.size})", saved = true)
            } catch (t: Throwable) {
                NotiDiag.logError("Ingest ($appLabel): ${t.stackTraceToString()}")
            }
        }
    }
}
