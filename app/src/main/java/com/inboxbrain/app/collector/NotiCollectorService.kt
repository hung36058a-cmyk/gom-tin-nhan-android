package com.inboxbrain.app.collector

import android.app.Notification
import android.content.ComponentName
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.inboxbrain.app.core.AppFilter
import com.inboxbrain.app.core.Folding
import com.inboxbrain.app.core.Graph
import com.inboxbrain.app.core.Prefs
import kotlinx.coroutines.launch

class NotiCollectorService : NotificationListenerService() {

    override fun onListenerConnected() {
        // backfill: dedupe bang hash chan trung
        try { activeNotifications?.forEach { handle(it) } } catch (_: Exception) {}
    }

    override fun onListenerDisconnected() {
        requestRebind(ComponentName(this, NotiCollectorService::class.java))
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = handle(sbn)

    private fun handle(sbn: StatusBarNotification) {
        val pkg = sbn.packageName
        if (AppFilter.isSystemNoise(packageName, pkg)) return
        if (sbn.isOngoing) return
        if (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return

        // Luon ghi nhan app nay da tung ban thong bao de user thay trong Cai dat va bat/tat tuy y
        val appLabel = Graph.appName(pkg)
        val postTime = sbn.postTime
        val enabled = Prefs.isAppEnabled(this, pkg)

        if (!enabled) {
            Graph.scope.launch {
                Graph.repo.recordSeenApp(pkg, appLabel, postTime)
            }
            return
        }

        val knownSelf = Prefs.selfName(this, pkg)
        val items = try {
            Extractor.extract(packageName, sbn, knownSelf)
        } catch (_: Exception) {
            return
        }
        if (items.isEmpty()) return

        // Luu tam contentIntent + RemoteInput (chi dung khi user bam nut, khong tu gui)
        items.firstOrNull()?.let { first ->
            val normTitle = ThreadNormalizer.normalizeTitle(first.title, first.pkg)
            val tk = ThreadNormalizer.threadKey(first.pkg, normTitle)
            NotificationActionCache.put(tk, sbn.notification, postTime)
        }

        Graph.scope.launch {
            Graph.repo.recordSeenApp(pkg, appLabel, postTime)
            for (e in items) {
                val h = Folding.sha256(e.pkg + "|" + sbn.key + "|" + e.body)
                Graph.repo.ingest(e, sbn.key, 0L, h)
            }
        }
    }
}
