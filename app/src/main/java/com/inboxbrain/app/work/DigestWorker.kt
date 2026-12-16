package com.inboxbrain.app.work

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.inboxbrain.app.R
import com.inboxbrain.app.core.Graph
import com.inboxbrain.app.core.Prefs
import com.inboxbrain.app.ui.MainActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import com.inboxbrain.app.domain.ShopRanking
import com.inboxbrain.app.domain.ShopPriceParser

object DigestNotifier {
    const val CHANNEL_ID = "shop_deals"
    private const val NOTI_ID = 7301

    fun ensureChannel(ctx: Context) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID, "Bản tin Shop", NotificationManager.IMPORTANCE_DEFAULT
        ).apply { description = "Giá mới thấp hơn ít nhất 10% so với nguồn khác" }
        nm.createNotificationChannel(channel)
    }

    fun channelBlocked(ctx: Context): Boolean =
        (ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
            .getNotificationChannel(CHANNEL_ID)?.importance == NotificationManager.IMPORTANCE_NONE

    fun canPost(ctx: Context): Boolean = hasPostPermission(ctx) &&
        NotificationManagerCompat.from(ctx).areNotificationsEnabled() && !channelBlocked(ctx)

    fun hasPostPermission(ctx: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= 33) {
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    suspend fun report(afterId: Long, count: Int) {
        val ctx = Graph.app
        if (!canPost(ctx) || !Prefs.digestEnabled(ctx)) return
        val rows = Graph.repo.observeShopOffers().first()
        val now = System.currentTimeMillis()
        val deal = ShopRanking.bestNewDeal(rows, afterId, now)
        val title = "Shop · $count tin bán mới"
        val summary = if (deal == null) "Xem tin rao, khuyến mãi và tình trạng hàng." else {
            val (offer, reference) = deal
            "Giá tốt · ${offer.product_name} · ${offer.shop_name} · ${offer.price_display} so với " +
                ShopPriceParser.formatVnd(reference) + " · ${ShopRanking.term(offer)}. Kiểm tra lại tồn kho."
        }
        if (post(ctx, title, summary, NOTI_ID)) Prefs.setLastDigestTs(ctx, now)
    }

    fun test(ctx: Context) = post(ctx, "Shop · Thông báo thử", "Đã bật thông báo giá tốt.", NOTI_ID)

    private fun post(ctx: Context, title: String, body: String, id: Int): Boolean {
        if (!canPost(ctx)) return false
        val intent = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            ctx,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val noti = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_noti_digest)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()

        return try {
            NotificationManagerCompat.from(ctx).notify(id, noti)
            true
        } catch (_: SecurityException) { false }
    }
}

// A queued worker from an older APK must never send an Inbox summary.
class DigestWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork() = Result.success()
}
