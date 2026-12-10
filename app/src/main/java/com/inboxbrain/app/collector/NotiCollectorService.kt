package com.inboxbrain.app.collector

import android.content.ComponentName
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.inboxbrain.app.core.Folding
import com.inboxbrain.app.core.Graph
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
        val items = try { Extractor.extract(packageName, sbn) } catch (_: Exception) { return }
        if (items.isEmpty()) return
        Graph.scope.launch {
            for (e in items) {
                val h = Folding.sha256(e.pkg + "|" + sbn.key + "|" + e.body)
                // un = 0 mac dinh: cung (hash) -> bi IGNORE; tin giong het nhung key khac -> hash khac
                Graph.repo.ingest(e, sbn.key, 0L, h)
            }
        }
    }
}
