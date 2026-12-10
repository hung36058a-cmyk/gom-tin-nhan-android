package com.inboxbrain.app.core

import android.content.Context

// Cấu hình user vô app tự chỉnh. Chứa: ten hien thi theo app, giong tra loi,
// beta tieng Trung, gio im lang + gio tom tat (P3/P4 doc lai).
object Prefs {
    private fun sp(ctx: Context) = ctx.getSharedPreferences("ib_prefs", Context.MODE_PRIVATE)

    fun selfName(ctx: Context, pkg: String): String =
        sp(ctx).getString("self_$pkg", "").orEmpty()

    fun setSelfName(ctx: Context, pkg: String, name: String) {
        sp(ctx).edit().putString("self_$pkg", name).apply()
    }

    // 0 = minh/ban (mac dinh), 1 = anh/chi, 2 = tieng anh
    fun replyStyle(ctx: Context): Int = sp(ctx).getInt("reply_style", 0)
    fun setReplyStyle(ctx: Context, v: Int) { sp(ctx).edit().putInt("reply_style", v).apply() }

    fun zhBeta(ctx: Context): Boolean = sp(ctx).getBoolean("zh_beta", false)
    fun setZhBeta(ctx: Context, v: Boolean) { sp(ctx).edit().putBoolean("zh_beta", v).apply() }

    fun dndStart(ctx: Context): String = sp(ctx).getString("dnd_start", "22:00").orEmpty()
    fun dndEnd(ctx: Context): String = sp(ctx).getString("dnd_end", "07:00").orEmpty()
    fun digestTime(ctx: Context): String = sp(ctx).getString("digest_time", "07:30").orEmpty()

    fun setTimes(ctx: Context, dndStart: String, dndEnd: String, digestTime: String) {
        sp(ctx).edit()
            .putString("dnd_start", dndStart)
            .putString("dnd_end", dndEnd)
            .putString("digest_time", digestTime)
            .apply()
    }
}
