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

    fun isAppEnabled(ctx: Context, pkg: String): Boolean =
        AppFilter.isDefaultAllowed(pkg) && sp(ctx).getBoolean(
            if (pkg == "com.zing.zalo") "sales_zalo" else "sales_telegram", true)

    fun setAppEnabled(ctx: Context, pkg: String, enabled: Boolean) {
        if (!AppFilter.isDefaultAllowed(pkg)) return
        sp(ctx).edit().putBoolean(if (pkg == "com.zing.zalo") "sales_zalo" else "sales_telegram", enabled).apply()
    }

    fun digestEnabled(ctx: Context): Boolean = sp(ctx).getBoolean("digest_enabled", true)
    fun setDigestEnabled(ctx: Context, v: Boolean) { sp(ctx).edit().putBoolean("digest_enabled", v).apply() }

    fun lastDigestTs(ctx: Context): Long = sp(ctx).getLong("last_digest_ts", 0L)
    fun setLastDigestTs(ctx: Context, ts: Long) { sp(ctx).edit().putLong("last_digest_ts", ts).apply() }

    // P3: duong dan file model Gemma-3-1B (.task) tren may
    fun modelPath(ctx: Context): String = sp(ctx).getString("llm_model_path", "").orEmpty()
    fun setModelPath(ctx: Context, path: String) { sp(ctx).edit().putString("llm_model_path", path).apply() }
}
