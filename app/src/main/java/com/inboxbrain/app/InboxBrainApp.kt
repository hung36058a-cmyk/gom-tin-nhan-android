package com.inboxbrain.app

import android.app.Application
import android.content.Intent
import com.inboxbrain.app.core.Graph
import com.inboxbrain.app.ui.CrashActivity
import com.inboxbrain.app.work.DigestNotifier
import com.inboxbrain.app.work.DigestScheduler
import kotlinx.coroutines.launch
import java.io.File

class InboxBrainApp : Application() {
    override fun onCreate() {
        super.onCreate()

        // Moi crash deu duoc ghi lai + mo man hinh loi (process rieng) de user
        // chup man hinh gui lai, thay vi app tat im lang.
        val system = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                File(filesDir, "crash.txt").writeText(e.stackTraceToString().take(6000))
                startActivity(
                    Intent(this, CrashActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                )
            } catch (_: Throwable) {}
            system?.uncaughtException(t, e)
        }

        Graph.init(this)
        // Process :crash chi dung de xem loi, khong can mo DB
        if (Application.getProcessName() != "$packageName:crash") {
            DigestNotifier.ensureChannel(this)
            DigestScheduler.scheduleNext(this)
            Graph.scope.launch { Graph.warmUp() }
        }
    }
}
