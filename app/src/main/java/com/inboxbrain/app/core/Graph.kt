package com.inboxbrain.app.core

import android.content.Context
import com.inboxbrain.app.data.DbFactory
import com.inboxbrain.app.data.Repo
import com.inboxbrain.app.data.db.InboxDb
import com.inboxbrain.app.llm.LlmClient
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.util.concurrent.ConcurrentHashMap

object Graph {
    lateinit var app: Context
        private set

    private val workerErrorFile: File get() = File(app.filesDir, "worker_error.txt")

    private val eh = CoroutineExceptionHandler { _, e ->
        val trace = e.stackTraceToString()
        NotiDiag.logError(trace)
        try { workerErrorFile.writeText(trace) } catch (_: Throwable) {}
    }
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + eh)
    // Ghi DB tuan tu tren 1 thread rieng de tranh tranh chap khoa SQLCipher khi nhieu bot Tele ban tin cung luc
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val ingestScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1) + eh)

    sealed interface DbState {
        data object Loading : DbState
        data object Ready : DbState
        data class Failed(val trace: String) : DbState
    }

    private val _dbState = MutableStateFlow<DbState>(DbState.Loading)
    val dbState: StateFlow<DbState> = _dbState

    private val _db by lazy { DbFactory.open(app) }
    val db: InboxDb get() = _db
    val repo: Repo by lazy { Repo(db) }
    val llm: LlmClient by lazy { LlmClient(app) }

    private val appNameCache = ConcurrentHashMap<String, String>()

    fun init(context: Context) {
        app = context.applicationContext
    }

    // Mo DB that su o thread nen thay vi trong luc ve UI:
    // loi (native lib, keystore, schema) hien len man hinh thay vi lam chet app.
    fun warmUp() {
        if (_dbState.value != DbState.Loading) return
        try {
            _db.openHelper.writableDatabase
            _dbState.value = DbState.Ready
        } catch (e: Throwable) {
            _dbState.value = DbState.Failed(e.stackTraceToString().take(4000))
        }
    }

    fun appName(pkg: String): String = appNameCache.getOrPut(pkg) {
        try {
            app.packageManager.getApplicationLabel(
                app.packageManager.getApplicationInfo(pkg, 0)
            ).toString()
        } catch (_: Exception) {
            AppFilter.friendlyName(pkg) ?: pkg
        }
    }
}
