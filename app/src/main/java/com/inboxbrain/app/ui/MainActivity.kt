package com.inboxbrain.app.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import com.inboxbrain.app.core.Graph
import com.inboxbrain.app.data.db.TaskItem

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { Root() } }
    }
}

@Composable
fun Root() {
    val ctx = LocalContext.current
    var tab by remember { mutableIntStateOf(0) }
    var openedConvId by remember { mutableStateOf<Long?>(null) }
    var granted by remember {
        mutableStateOf(NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName))
    }

    val dbState by Graph.dbState.collectAsState()
    val openTasks by if (dbState == Graph.DbState.Ready) {
        Graph.repo.observeOpenTasks().collectAsState(initial = emptyList<TaskItem>())
    } else {
        remember { mutableStateOf(emptyList<TaskItem>()) }
    }

    val convId = openedConvId
    if (convId != null) {
        ThreadScreen(convId = convId, onBack = { openedConvId = null })
        return
    }

    val taskLabel = if (openTasks.isNotEmpty()) "Việc (${openTasks.size})" else "Việc cần làm"
    val tabs = listOf("Hộp thư", taskLabel, "Cài đặt")

    Scaffold(
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { i, t ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { tab = i },
                        icon = {},
                        label = { Text(t) },
                    )
                }
            }
        }
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().padding(12.dp)) {
            when (tab) {
                0 -> InboxScreen(
                    onOpenConv = { openedConvId = it },
                    onOpenTasks = { tab = 1 },
                )
                1 -> TasksScreen(
                    onOpenConv = { openedConvId = it },
                )
                2 -> SettingsScreen(
                    granted = granted,
                    onCheck = {
                        granted = NotificationManagerCompat.getEnabledListenerPackages(ctx)
                            .contains(ctx.packageName)
                    },
                )
            }
        }
    }
}
