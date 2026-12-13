package com.inboxbrain.app.work

import android.content.Context
import androidx.work.*
import com.inboxbrain.app.core.Folding
import com.inboxbrain.app.core.Graph
import com.inboxbrain.app.core.Prefs
import com.inboxbrain.app.data.db.Conversation
import com.inboxbrain.app.domain.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.TimeUnit

object ShopSync {
    private const val NAME = "shop-prices-15m"
    private val lock = Mutex()
    private val storage get() = Graph.app.getSharedPreferences(NAME, Context.MODE_PRIVATE)
    val status by lazy { MutableStateFlow(storage.getString("last", null) ?: "Chưa chạy") }
    fun enabled() = storage.getBoolean("on", true)

    fun page(c: Conversation): String? {
        if (!c.is_shop || c.app_pkg != ShopLinks.WEB) return null
        val url = ShopLinks.https(c.shop_username) ?: return null
        // Never fetch an address pasted into chat, attached to a quote, or edited as a contact.
        return url.takeIf { c.thread_key == "export:" + Folding.sha256("web:$url") }
    }

    fun setEnabled(active: Boolean) {
        storage.edit().putBoolean("on", active).apply()
        schedule()
    }

    fun schedule() {
        val wm = WorkManager.getInstance(Graph.app)
        if (!enabled()) {
            wm.cancelUniqueWork(NAME)
            return
        }
        val task = PeriodicWorkRequestBuilder<ShopWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        wm.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, task)
    }

    suspend fun refresh() = withContext(Dispatchers.IO) {
        lock.withLock {
            status.value = "Đang cập nhật…"
            try {
                Graph.warmUp()
                val sources = Graph.repo.observeTelegramConversations().first().filter { it.is_shop }
                val urls = sources.mapNotNull(::page).distinct()
                var ok = 0
                var count = 0
                val tg = if (Prefs.isAppEnabled(Graph.app, ShopLinks.TELEGRAM)) {
                    try { TelegramReader.refresh(sources) }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { "Lỗi kết nối Telegram" }
                } else "Bộ lọc Telegram đã tắt"
                for (url in urls) {
                    ensureActive()
                    try {
                        val shop = WebPrices.read(url) ?: continue
                        ensureActive()
                        count += Graph.repo.saveHistory(listOf(shop), onlyEnabled = true)
                        ok++
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { /* Never mark missing pages or network errors as sold out. */ }
                }
                val now = android.text.format.DateFormat.format("dd/MM HH:mm", System.currentTimeMillis())
                val label = "$now · $tg · Web $ok/${urls.size} ($count giá đã lưu)"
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
        if (!ShopSync.enabled()) return Result.success()
        return try {
            ShopSync.refresh()
            Result.success()
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { Result.retry() }
    }
}
