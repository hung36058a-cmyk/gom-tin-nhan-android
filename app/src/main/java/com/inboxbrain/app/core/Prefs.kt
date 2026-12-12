package com.inboxbrain.app.core

import android.content.Context

// Cấu hình user vô app tự chỉnh. Chứa: ten hien thi theo app, giong tra loi,
// beta tieng Trung, gio im lang + gio tom tat (P3/P4 doc lai).
object Prefs {
    private fun sp(ctx: Context) = ctx.getSharedPreferences("ib_prefs", Context.MODE_PRIVATE)

    fun hiddenTelegramChats(ctx: Context): Set<String> =
        sp(ctx).getStringSet("hidden_telegram_chats", emptySet()).orEmpty()

    fun setHiddenTelegramChats(ctx: Context, keys: Set<String>) {
        sp(ctx).edit().putStringSet("hidden_telegram_chats", keys).apply()
    }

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

    // Loc app: neu user bat "Gom tat ca app" -> cho qua het (tru he thong);
    // neu tat -> theo y user tung app, mac dinh chi bat app nhan tin/mail/SMS.
    fun allowAllApps(ctx: Context): Boolean = sp(ctx).getBoolean("allow_all_apps", false)
    fun setAllowAllApps(ctx: Context, v: Boolean) { sp(ctx).edit().putBoolean("allow_all_apps", v).apply() }

    fun isAppEnabled(ctx: Context, pkg: String): Boolean {
        val key = "app_en_$pkg"
        val p = sp(ctx)
        if (p.contains(key)) return p.getBoolean(key, false)
        if (allowAllApps(ctx)) return true
        return AppFilter.isDefaultAllowed(pkg)
    }

    fun setAppEnabled(ctx: Context, pkg: String, enabled: Boolean) {
        sp(ctx).edit().putBoolean("app_en_$pkg", enabled).apply()
    }

    fun digestEnabled(ctx: Context): Boolean = sp(ctx).getBoolean("digest_enabled", true)
    fun setDigestEnabled(ctx: Context, v: Boolean) { sp(ctx).edit().putBoolean("digest_enabled", v).apply() }

    fun lastDigestTs(ctx: Context): Long = sp(ctx).getLong("last_digest_ts", 0L)
    fun setLastDigestTs(ctx: Context, ts: Long) { sp(ctx).edit().putLong("last_digest_ts", ts).apply() }

    // P3: duong dan file model Gemma-3-1B (.task) tren may
    fun modelPath(ctx: Context): String = sp(ctx).getString("llm_model_path", "").orEmpty()
    fun setModelPath(ctx: Context, path: String) { sp(ctx).edit().putString("llm_model_path", path).apply() }
}
