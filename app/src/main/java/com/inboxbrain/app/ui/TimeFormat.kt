package com.inboxbrain.app.ui

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object TimeFormat {
    private val hm = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val dm = SimpleDateFormat("dd/MM", Locale.getDefault())
    private val dmHm = SimpleDateFormat("dd/MM HH:mm", Locale.getDefault())

    @Synchronized
    fun shortTime(ts: Long, nowMs: Long = System.currentTimeMillis()): String {
        if (ts <= 0L) return ""
        val now = Calendar.getInstance().apply { timeInMillis = nowMs }
        val cal = Calendar.getInstance().apply { timeInMillis = ts }
        return when {
            sameDay(now, cal) -> hm.format(Date(ts))
            isYesterday(now, cal) -> "Hôm qua"
            else -> dm.format(Date(ts))
        }
    }

    @Synchronized
    fun fullTime(ts: Long, nowMs: Long = System.currentTimeMillis()): String {
        if (ts <= 0L) return ""
        val now = Calendar.getInstance().apply { timeInMillis = nowMs }
        val cal = Calendar.getInstance().apply { timeInMillis = ts }
        return when {
            sameDay(now, cal) -> hm.format(Date(ts))
            isYesterday(now, cal) -> "Hôm qua ${hm.format(Date(ts))}"
            else -> dmHm.format(Date(ts))
        }
    }

    private fun sameDay(a: Calendar, b: Calendar): Boolean =
        a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
            a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)

    private fun isYesterday(now: Calendar, target: Calendar): Boolean {
        val y = (now.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
        return sameDay(y, target)
    }
}
