package com.inboxbrain.app.work

import android.content.Context
import androidx.work.*
import com.inboxbrain.app.core.Graph
import com.inboxbrain.app.core.Prefs
import com.inboxbrain.app.domain.ShopLinks
import com.inboxbrain.app.collector.NotiCollectorService
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.TimeUnit

object ShopSync {
    const val INTERVAL_MINUTES = 100L
    private const val NAME = "sales-backfill-100m"
    private val lock = Mutex()
    private val storage get() = Graph.app.getSharedPreferences(NAME, Context.MODE_PRIVATE)
    val status by lazy { MutableStateFlow(storage.getString("last", null) ?: "Chưa quét") }
    fun enabled() = storage.getBoolean("on", true)

    fun setEnabled(active: Boolean) {
        storage.edit().putBoolean("on", active).apply()
        schedule()
    }

    fun startTime() = storage.getLong("started", Long.MAX_VALUE)
    fun acceptTime(ts: Long) = enabled() && ts >= startTime() && ts <= System.currentTimeMillis()

    fun schedule() {
        if (!storage.contains("started")) storage.edit().putLong("started", System.currentTimeMillis()).commit()
        val wm = WorkManager.getInstance(Graph.app)
        listOf("shop-prices-15m", "inbox_digest_75m", "daily_morning_digest").forEach { wm.cancelUniqueWork(it) }
        if (!enabled()) {
            wm.cancelUniqueWork(NAME)
            return
        }
        val task = PeriodicWorkRequestBuilder<ShopWorker>(INTERVAL_MINUTES, TimeUnit.MINUTES)
            .setInitialDelay(INTERVAL_MINUTES, TimeUnit.MINUTES).addTag(NAME).build()
        wm.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, task)
    }

    fun isCurrent(tags: Set<String>) = NAME in tags

    suspend fun refresh() = withContext(Dispatchers.IO) {
        lock.withLock {
            status.value = "Đang cập nhật…"
            try {
                Graph.warmUp()
                val previous = Graph.repo.lastMessageId()
                val count = NotiCollectorService.scanActive()
                val visible = count?.let { "$it thông báo đang hiển thị" } ?: "Chưa kết nối quyền đọc"
                val tg = if (Prefs.isAppEnabled(Graph.app, ShopLinks.TELEGRAM)) {
                    try { withTimeoutOrNull(420_000L) { TelegramReader.refresh() } ?: "Quét Telegram chưa xong" }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { "Lỗi kết nối Telegram" }
                } else "Đã tắt Telegram"
                val now = android.text.format.DateFormat.format("dd/MM HH:mm", System.currentTimeMillis())
                val added = Graph.repo.newSalesSince(previous)
                if (added > 0 && enabled() && Prefs.digestEnabled(Graph.app)) DigestNotifier.report(previous, added)
                val label = "$now · $added tin bán mới · $visible · $tg"
                storage.edit().putString("last", label).apply()
                status.value = label
            } finally {
                if (status.value == "Đang cập nhật…") status.value = "Chưa cập nhật được"
            }
        }
    }
}

class ShopWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        if (!ShopSync.enabled() || !ShopSync.isCurrent(tags)) return Result.success()
        return try {
            ShopSync.refresh()
            Result.success()
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { Result.failure() }
    }
}
