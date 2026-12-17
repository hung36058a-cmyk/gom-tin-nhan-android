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
    val published by lazy { MutableStateFlow(storage.getLong("published", 0L)) }
    private val initLock = Mutex()
    suspend fun initSnapshot() = initLock.withLock {
        if (!storage.contains("published")) {
            val id = Graph.repo.lastMessageId()
            storage.edit().putLong("published", id).commit()
            published.value = id
        }
    }
    fun lastScan() = storage.getLong("last_scan_ms", 0L)
    fun enabled() = storage.getBoolean("on", true)

    fun setEnabled(active: Boolean) {
        storage.edit().putBoolean("on", active).apply()
        schedule()
    }

    fun startTime() = storage.getLong("started", Long.MAX_VALUE)
    fun acceptTime(ts: Long) = enabled() && ts >= startTime() && ts <= System.currentTimeMillis()

    fun schedule() {
        if (!storage.contains("started")) storage.edit().putLong("started", System.currentTimeMillis()).commit()
        DailyAlarm.schedule(Graph.app)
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
                initSnapshot()
                val previous = published.value
                val prices = async { PriceBook.refresh() }
                val count = NotiCollectorService.scanActive()
                val visible = count?.let { "$it thông báo đang hiển thị" } ?: "Chưa kết nối quyền đọc"
                val tg = if (Prefs.isAppEnabled(Graph.app, ShopLinks.TELEGRAM)) {
                    try { withTimeoutOrNull(420_000L) { TelegramReader.refresh() } ?: "Quét Telegram chưa xong" }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { "Lỗi kết nối Telegram" }
                } else "Đã tắt Telegram"
                prices.await()
                if (!enabled()) return@withLock
                val end = Graph.repo.lastMessageId()
                val now = android.text.format.DateFormat.format("dd/MM HH:mm", System.currentTimeMillis())
                val added = Graph.repo.newSalesSince(previous)
                val stamp = System.currentTimeMillis()
                val label = "$now · $added tin bán mới · $visible · $tg"
                storage.edit().putString("last", label).putLong("last_scan_ms", stamp).putLong("published", end).commit()
                published.value = end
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
