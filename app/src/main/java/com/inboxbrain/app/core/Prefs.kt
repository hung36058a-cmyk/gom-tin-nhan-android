package com.inboxbrain.app.core

import android.content.Context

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

    fun shouldAskPostPermission(ctx: Context) = !sp(ctx).getBoolean("asked_digest_post", false)
    fun markPostPermissionAsked(ctx: Context) {
        sp(ctx).edit().putBoolean("asked_digest_post", true).apply()
    }

    // Loc app: neu user bat "Gom tat ca app" -> cho qua het (tru he thong);
    // neu tat -> theo y user tung app, mac dinh chi bat app nhan tin/mail/SMS.
    fun allowAllApps(ctx: Context): Boolean = sp(ctx).getBoolean("allow_all_apps", true)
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
