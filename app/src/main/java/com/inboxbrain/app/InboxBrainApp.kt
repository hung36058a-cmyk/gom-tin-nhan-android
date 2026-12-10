package com.inboxbrain.app

import android.app.Application
import com.inboxbrain.app.core.Graph

class InboxBrainApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Graph.init(this)
    }
}
