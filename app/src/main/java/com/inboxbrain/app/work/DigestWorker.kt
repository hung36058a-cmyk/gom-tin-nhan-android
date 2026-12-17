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
import androidx.work.WorkerParameters
import android.app.AlarmManager
import android.content.BroadcastReceiver
import com.inboxbrain.app.domain.OfficialPrices
import java.time.Instant
import java.time.LocalTime
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
        ).apply { description = "So với giá hãng lúc 17:00 giờ Đài Loan" }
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

    private val lock = Mutex()
    suspend fun report() = lock.withLock {
        val ctx = Graph.app
        val now = System.currentTimeMillis()
        if (!canPost(ctx) || !ShopSync.enabled() || !Prefs.digestEnabled(ctx) ||
            !DailyTime.due(now, Prefs.lastDigestTs(ctx))) return@withLock
        Graph.warmUp()
        ShopSync.initSnapshot()
        val scan = ShopSync.lastScan()
        val rows = Graph.repo.observeShopOffers().first()
        val deals = OfficialPrices.deals(rows, now, PriceBook.rates.value)
        val stamp = if (scan == 0L) "Chưa có lượt quét" else
            "Quét " + java.time.format.DateTimeFormatter.ofPattern("HH:mm dd/MM")
                .withZone(OfficialPrices.zone).format(Instant.ofEpochMilli(scan))
        val title = "Shop · $stamp"
        val summary = when {
            scan == 0L -> "Chưa có bảng giá mới để so với hãng."
            deals.isEmpty() -> "Chưa thấy gói tháng rẻ hơn hãng trong các báo giá có thể đối chiếu."
            else -> deals.take(7).joinToString("\n") { m ->
                val o = m.offer
                val shop = o.shop_name.lines().first().take(36)
                "${o.product_name} · $shop · ${o.price_display} / hãng ≈${ShopPriceParser.formatVnd(m.original)} (−${m.saving}%)"
            } + if (deals.size > 7) "\nCòn ${deals.size - 7} báo giá trong Shop" else ""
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

object DailyTime {
    private fun local(ms: Long) = Instant.ofEpochMilli(ms).atZone(OfficialPrices.zone)
    fun due(now: Long, last: Long) = local(now).hour >= 17 && local(last).toLocalDate() < local(now).toLocalDate()
    fun next(now: Long): Long {
        val today = local(now).with(LocalTime.of(17, 0))
        return (if (local(now) >= today) today.plusDays(1) else today).toInstant().toEpochMilli()
    }
}

class DailyAlarm : BroadcastReceiver() {
    companion object {
        const val ACTION = "com.inboxbrain.app.SHOP_DAILY"
        fun schedule(ctx: Context) {
            val am = ctx.getSystemService(AlarmManager::class.java) ?: return
            val pi = PendingIntent.getBroadcast(ctx, 1700, Intent(ctx, DailyAlarm::class.java).setAction(ACTION),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            if (!ShopSync.enabled() || !Prefs.digestEnabled(ctx)) { am.cancel(pi); return }
            val time = DailyTime.next(System.currentTimeMillis())
            if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) {
                try {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, pi)
                    return
                } catch (_: SecurityException) { /* Permission was revoked. */ }
            }
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, pi)
        }
    }

    override fun onReceive(ctx: Context, intent: Intent) {
        schedule(ctx)
        if (intent.action != ACTION) return
        val pending = goAsync()
        Graph.scope.launch {
            try { DigestNotifier.report() } finally { pending.finish() }
        }
    }
}
