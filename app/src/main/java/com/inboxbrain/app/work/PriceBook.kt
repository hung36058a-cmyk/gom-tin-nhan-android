package com.inboxbrain.app.work

import android.content.Context
import com.inboxbrain.app.core.Graph
import com.inboxbrain.app.domain.OfficialPrices
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.jsoup.Jsoup

object PriceBook {
    private val store get() = Graph.app.getSharedPreferences("public_prices", Context.MODE_PRIVATE)
    private fun read() = OfficialPrices.sources.keys.mapNotNull { name ->
        val amount = store.getString(name, null)?.toDoubleOrNull() ?: return@mapNotNull null
        name to OfficialPrices.Quote(amount, store.getLong("at-$name", 0L))
    }.toMap()
    val rates by lazy { MutableStateFlow(read()) }

    // Constant list of public pages, independent of the user's messages and interests.
    suspend fun refresh() = supervisorScope {
        OfficialPrices.sources.entries.groupBy { it.value.url }.map { (url, sources) ->
            launch(Dispatchers.IO) {
                try {
                    val response = Jsoup.connect(url).userAgent("InboxBrain/0.5.16")
                        .header("Accept-Language", "en-US").followRedirects(false)
                        .maxBodySize(2_000_000).timeout(8500).execute()
                    if (response.statusCode() != 200) return@launch
                    val text = response.parse().text()
                    val edit = store.edit()
                    for ((name, source) in sources) {
                        val amount = source.parse(text) ?: continue
                        edit.putString(name, amount.toString()).putLong("at-$name", System.currentTimeMillis())
                    }
                    edit.apply()
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { /* Keep dated, bounded fallback. */ }
            }
        }.joinAll()
        rates.value = read()
    }
}
