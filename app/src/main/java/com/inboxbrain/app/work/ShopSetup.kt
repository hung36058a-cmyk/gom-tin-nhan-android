package com.inboxbrain.app.work

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.*
import com.inboxbrain.app.core.Graph
import com.inboxbrain.app.core.Prefs
import com.inboxbrain.app.domain.ShopLinks
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

// Restricted by android.permission.DUMP. No credentials, shop names or message text.
class ShopSetup : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) {
            "com.inboxbrain.app.ENABLE_SHOP_MENUS" -> {
                TelegramReader.setMenus(true)
                Prefs.setDigestEnabled(ctx, true)
                ShopSync.setEnabled(true)
                val task = PeriodicWorkRequestBuilder<ShopWorker>(ShopSync.INTERVAL_MINUTES, TimeUnit.MINUTES)
                    .addTag("sales-backfill-100m").build()
                WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("sales-backfill-100m",
                    ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE, task)
                resultData = "Scheduled"
            }
            "com.inboxbrain.app.SHOP_STATUS" -> {
                val pending = goAsync()
                Graph.scope.launch {
                    try {
                        Graph.warmUp()
                        val rows = Graph.repo.observeShopOffers().first()
                        val zalo = rows.count { it.offer.pkg == ShopLinks.ZALO }
                        pending.resultData = "menus=${TelegramReader.menusEnabled()} daily=${Prefs.digestEnabled(ctx)} " +
                            "zaloOn=${Prefs.isAppEnabled(ctx, ShopLinks.ZALO)} zalo=$zalo tg=${rows.size - zalo} " +
                            "rates=${PriceBook.rates.value.size} " + ShopSync.status.value
                    } finally { pending.finish() }
                }
            }
        }
    }
}
