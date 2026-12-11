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
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.inboxbrain.app.R
import com.inboxbrain.app.core.Graph
import com.inboxbrain.app.core.Prefs
import com.inboxbrain.app.ui.MainActivity
import java.util.Calendar
import java.util.concurrent.TimeUnit

object DigestNotifier {
    const val CHANNEL_ID = "inboxbrain_digest"
    private const val NOTI_ID = 7301

    fun ensureChannel(ctx: Context) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "Tóm tắt tin nhắn sáng",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Gom nhanh tin chưa đọc, việc cần làm và tin chờ trả lời lúc 7:30 sáng"
            }
            nm.createNotificationChannel(ch)
        }
    }

    fun hasPostPermission(ctx: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= 33) {
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    suspend fun postDigest(ctx: Context, forceWhenEmpty: Boolean = false): Boolean {
        if (!hasPostPermission(ctx)) return false
        ensureChannel(ctx)
        Graph.warmUp()
        val summary = Graph.repo.buildDigest()
        if (summary.isEmpty && !forceWhenEmpty) return false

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
            .setContentTitle("Tóm tắt Gom tin nhắn")
            .setContentText(summary.headline)
            .setStyle(NotificationCompat.BigTextStyle().bigText(summary.notificationBody))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()

        NotificationManagerCompat.from(ctx).notify(NOTI_ID, noti)
        Prefs.setLastDigestTs(ctx, System.currentTimeMillis())
        return true
    }
}

object DigestScheduler {
    private const val UNIQUE_WORK = "daily_morning_digest"

    fun computeDelayMs(timeHm: String, nowMs: Long = System.currentTimeMillis()): Long {
        val parts = timeHm.split(":")
        val hour = parts.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 23) ?: 7
        val minute = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 59) ?: 30
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= nowMs + 60_000L) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        return (cal.timeInMillis - nowMs).coerceAtLeast(60_000L)
    }

    fun scheduleNext(ctx: Context) {
        if (!Prefs.digestEnabled(ctx)) {
            WorkManager.getInstance(ctx).cancelUniqueWork(UNIQUE_WORK)
            return
        }
        val delayMs = computeDelayMs(Prefs.digestTime(ctx))
        val req = OneTimeWorkRequestBuilder<DigestWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork(
            UNIQUE_WORK,
            ExistingWorkPolicy.REPLACE,
            req,
        )
    }
}

class DigestWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        try {
            if (Prefs.digestEnabled(applicationContext)) {
                DigestNotifier.postDigest(applicationContext, forceWhenEmpty = false)
            }
        } catch (_: Throwable) {
            // Khong lam crash nen neu DB dang khoi dong hoac mat quyen
        } finally {
            DigestScheduler.scheduleNext(applicationContext)
        }
        return Result.success()
    }
}
