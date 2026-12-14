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
import java.util.concurrent.TimeUnit

object DigestNotifier {
    const val CHANNEL_ID = "inboxbrain_digest"
    private const val NOTI_ID = 7301

    fun ensureChannel(ctx: Context) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID, "Bản tin Inbox", NotificationManager.IMPORTANCE_DEFAULT
        ).apply { description = "Số tin chưa đọc theo ứng dụng, mỗi 1 giờ 15 phút" }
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

    suspend fun postDigest(ctx: Context, test: Boolean = false): Boolean {
        if (!canPost(ctx)) return false
        ensureChannel(ctx)
        Graph.warmUp()
        val summary = Graph.repo.buildDigest()
        if (!test && !Prefs.digestEnabled(ctx)) return false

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
            .setContentTitle(if (test) "Bản tin thử" else "Inbox Brain · Tin chưa đọc")
            .setContentText(summary.headline)
            .setStyle(NotificationCompat.BigTextStyle().bigText(summary.notificationBody))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()

        NotificationManagerCompat.from(ctx).notify(NOTI_ID, noti)
        if (!test) Prefs.setLastDigestTs(ctx, System.currentTimeMillis())
        return true
    }
}

object DigestScheduler {
    const val INTERVAL_MINUTES = 75L
    private const val UNIQUE_WORK = "inbox_digest_75m"

    fun scheduleNext(ctx: Context) {
        val manager = WorkManager.getInstance(ctx)
        manager.cancelUniqueWork("daily_morning_digest")
        if (!Prefs.digestEnabled(ctx)) {
            manager.cancelUniqueWork(UNIQUE_WORK)
            return
        }
        val work = PeriodicWorkRequestBuilder<DigestWorker>(INTERVAL_MINUTES, TimeUnit.MINUTES)
            .setInitialDelay(INTERVAL_MINUTES, TimeUnit.MINUTES)
            .addTag(UNIQUE_WORK)
            .build()
        // Reopening the app must never restart the 75-minute clock.
        manager.enqueueUniquePeriodicWork(UNIQUE_WORK, ExistingPeriodicWorkPolicy.KEEP, work)
    }

    fun isCurrent(tags: Set<String>) = UNIQUE_WORK in tags
}

class DigestWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        if (!DigestScheduler.isCurrent(tags) || !Prefs.digestEnabled(applicationContext)) {
            return Result.success()
        }
        return try {
            DigestNotifier.postDigest(applicationContext)
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            com.inboxbrain.app.core.NotiDiag.logError("Bản tin: ${e.javaClass.simpleName}")
            if (runAttemptCount < 2) Result.retry() else Result.failure()
        }
    }
}
