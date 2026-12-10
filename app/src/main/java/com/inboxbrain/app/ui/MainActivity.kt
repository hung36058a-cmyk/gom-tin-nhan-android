package com.inboxbrain.app.ui

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import com.inboxbrain.app.core.Graph
import com.inboxbrain.app.data.db.ConvRow
import com.inboxbrain.app.data.db.Message

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { Root() } }
    }

    private fun listenerGranted() =
        NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    fun Root() {
        var tab by remember { mutableIntStateOf(0) }
        var granted by remember { mutableStateOf(listenerGranted()) }
        Scaffold(
            bottomBar = {
                NavigationBar {
                    listOf("Hop thu", "Viec can lam", "Nhap").forEachIndexed { i, t ->
                        NavigationBarItem(selected = tab == i, onClick = { tab = i },
                            icon = {}, label = { Text(t) })
                    }
                }
            }
        ) { pad ->
            Column(Modifier.padding(pad).fillMaxSize().padding(12.dp)) {
                if (!granted) {
                    Card(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                        Column(Modifier.padding(12.dp)) {
                            Text("Can cap quyen doc thong bao")
                            Button(onClick = {
                                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                            }) { Text("Mo cai dat") }
                            TextButton(onClick = { granted = listenerGranted() }) { Text("Kiem tra lai") }
                        }
                    }
                }
                if (tab == 0) Inbox() else Text("P2/P3")
            }
        }
    }

    @Composable
    fun Inbox() {
        var q by remember { mutableStateOf("") }
        val convs by Graph.repo.observeConversations().collectAsState(initial = emptyList<ConvRow>())
        var results by remember { mutableStateOf<List<Message>>(emptyList()) }
        LaunchedEffect(q) { results = if (q.isBlank()) emptyList() else Graph.repo.search(q) }

        OutlinedTextField(value = q, onValueChange = { q = it },
            modifier = Modifier.fillMaxWidth(), label = { Text("Tim xuyen app") }, singleLine = true)
        LazyColumn {
            if (q.isBlank()) {
                items(convs) { r ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Text("${Graph.appName(r.c.app_pkg)} · ${r.c.title}" +
                            if (r.c.unread_count > 0) " (${r.c.unread_count})" else "",
                            style = MaterialTheme.typography.titleSmall)
                        Text(r.preview.orEmpty(), maxLines = 2)
                    }
                    Divider()
                }
            } else {
                items(results) { m ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Text("${Graph.appName(m.pkg)} · ${m.sender.orEmpty()}",
                            style = MaterialTheme.typography.titleSmall)
                        Text(m.body, maxLines = 3)
                    }
                    Divider()
                }
            }
        }
    }
}
