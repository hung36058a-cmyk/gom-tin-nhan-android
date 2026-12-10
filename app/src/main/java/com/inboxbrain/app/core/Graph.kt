package com.inboxbrain.app.core

import android.content.Context
import com.inboxbrain.app.data.Repo
import com.inboxbrain.app.data.DbFactory
import com.inboxbrain.app.data.db.InboxDb
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.util.concurrent.ConcurrentHashMap

object Graph {
    lateinit var app: Context
        private set

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _db by lazy { DbFactory.open(app) }
    val db: InboxDb get() = _db
    val repo: Repo by lazy { Repo(db) }

    private val appNameCache = ConcurrentHashMap<String, String>()

    fun init(context: Context) {
        app = context.applicationContext
    }

    fun appName(pkg: String): String = appNameCache.getOrPut(pkg) {
        try {
            app.packageManager.getApplicationLabel(
                app.packageManager.getApplicationInfo(pkg, 0)
            ).toString()
        } catch (_: Exception) {
            pkg
        }
    }
}
