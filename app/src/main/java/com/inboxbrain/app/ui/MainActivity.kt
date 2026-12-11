package com.inboxbrain.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import com.inboxbrain.app.core.Graph
import com.inboxbrain.app.core.Prefs
import com.inboxbrain.app.data.db.ConvRow
import com.inboxbrain.app.data.db.Message
import com.inboxbrain.app.data.db.SelfName

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { Root() } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Root() {
    val ctx = LocalContext.current
    var tab by remember { mutableIntStateOf(0) }
    var granted by remember {
        mutableStateOf(NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName))
    }
    Scaffold(
        bottomBar = {
            NavigationBar {
                listOf("Hộp thư", "Việc cần làm", "Cài đặt").forEachIndexed { i, t ->
                    NavigationBarItem(selected = tab == i, onClick = { tab = i }, icon = {}, label = { Text(t) })
                }
            }
        }
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().padding(12.dp)) {
            when (tab) {
                0 -> Inbox()
                1 -> Text("P2: việc cần làm sẽ hiện ở đây")
                2 -> SettingsTab(granted, onCheck = {
                    granted = NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)
                })
            }
        }
    }
}

@Composable
fun Inbox() {
    val ctx = LocalContext.current
    val dbState by Graph.dbState.collectAsState()
    when (val s = dbState) {
        is Graph.DbState.Loading -> Box(
            Modifier.fillMaxWidth().padding(32.dp),
            contentAlignment = Alignment.Center,
        ) { CircularProgressIndicator() }

        is Graph.DbState.Failed -> Column {
            Text("Không mở được kho dữ liệu", style = MaterialTheme.typography.titleMedium)
            Text(
                "Bấm \"Chép lỗi\" rồi gửi lại cho tôi qua chat để tôi sửa chính xác chỗ gãy.",
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(8.dp))
            Button(onClick = {
                val cm = ctx.getSystemService("clipboard") as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("gomtinnhan_error", s.trace))
            }) { Text("Chép lỗi") }
            Spacer(Modifier.height(8.dp))
            SelectionContainer {
                Text(
                    s.trace,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.height(240.dp).verticalScroll(rememberScrollState()),
                )
            }
        }

        Graph.DbState.Ready -> InboxReady()
    }
}

@Composable
fun InboxReady() {
    var q by remember { mutableStateOf("") }
    val convs by Graph.repo.observeConversations().collectAsState(initial = emptyList<ConvRow>())
    var results by remember { mutableStateOf<List<Message>>(emptyList()) }
    LaunchedEffect(q) { results = if (q.isBlank()) emptyList() else Graph.repo.search(q) }

    OutlinedTextField(
        value = q, onValueChange = { q = it },
        modifier = Modifier.fillMaxWidth(),
        label = { Text("Tìm xuyên app") }, singleLine = true,
    )
    LazyColumn {
        if (q.isBlank()) {
            items(convs) { r ->
                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    Text(
                        "${Graph.appName(r.c.app_pkg)} · ${r.c.title}" +
                            if (r.c.unread_count > 0) " (${r.c.unread_count})" else "",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(r.preview.orEmpty(), maxLines = 2)
                }
                HorizontalDivider()
            }
        } else {
            items(results) { m ->
                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    Text("${Graph.appName(m.pkg)} · ${m.sender.orEmpty()}", style = MaterialTheme.typography.titleSmall)
                    Text(m.body, maxLines = 3)
                }
                HorizontalDivider()
            }
        }
    }
}

@Composable
fun SettingsTab(granted: Boolean, onCheck: () -> Unit) {
    val ctx = LocalContext.current
    var candidates by remember { mutableStateOf<List<SelfName>>(emptyList()) }
    LaunchedEffect(Unit) { candidates = Graph.repo.selfCandidates() }
    val byPkg = candidates.groupBy { it.pkg }
    var replyStyle by remember { mutableIntStateOf(Prefs.replyStyle(ctx)) }
    var zhBeta by remember { mutableStateOf(Prefs.zhBeta(ctx)) }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!granted) {
            item {
                Card {
                    Column(Modifier.padding(12.dp)) {
                        Text("Chưa có quyền đọc thông báo", style = MaterialTheme.typography.titleSmall)
                        Text("Không có quyền này app không gom được tin.", style = MaterialTheme.typography.bodySmall)
                        Row {
                            Button(onClick = {
                                ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                            }) { Text("Mở cài đặt") }
                            Spacer(Modifier.width(8.dp))
                            TextButton(onClick = onCheck) { Text("Kiểm tra lại") }
                        }
                    }
                }
            }
        }
        item { Text("Tên của bạn theo app", style = MaterialTheme.typography.titleMedium) }
        if (byPkg.isEmpty()) {
            item {
                Text(
                    "Chưa dò được. Nhắn vài tin trong Zalo/Messenger (tin bạn GỬI đi), rồi quay lại đây — app tự liệt kê tên hiển thị của bạn để chọn.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        byPkg.forEach { (pkg, list) ->
            item {
                Card {
                    Column(Modifier.padding(12.dp)) {
                        Text(Graph.appName(pkg), style = MaterialTheme.typography.titleSmall)
                        val chosen = Prefs.selfName(ctx, pkg)
                        if (chosen.isNotBlank()) Text("Đang chọn: $chosen", style = MaterialTheme.typography.bodySmall)
                        list.forEach { s ->
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("${s.name}  (xuất hiện ${s.count} lần)")
                                if (chosen != s.name) {
                                    TextButton(onClick = { Prefs.setSelfName(ctx, pkg, s.name) }) { Text("Chọn") }
                                } else Text("✓", style = MaterialTheme.typography.titleMedium)
                            }
                        }
                    }
                }
            }
        }
        item { Text("Giọng trả lời (dùng cho AI soạn nháp sau này)", style = MaterialTheme.typography.titleMedium) }
        item {
            listOf("Mình / bạn (thân mật)", "Anh / chị (xã giao)", "Tiếng Anh").forEachIndexed { i, label ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = replyStyle == i, onClick = {
                        replyStyle = i; Prefs.setReplyStyle(ctx, i)
                    })
                    Text(label)
                }
            }
        }
        item {
            Card {
                Row(
                    Modifier.padding(12.dp).fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Tiếng Trung (beta)", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Tắt trước. Bật khi bạn cần AI xử lý tin tiếng Trung — model sẽ được tải thêm lúc bật.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Switch(checked = zhBeta, onCheckedChange = { zhBeta = it; Prefs.setZhBeta(ctx, it) })
                }
            }
        }
        item {
            Card {
                Column(Modifier.padding(12.dp)) {
                    Text("Thời gian (đổi được ở bản sau)", style = MaterialTheme.typography.titleSmall)
                    Text("Im lặng: ${Prefs.dndStart(ctx)} – ${Prefs.dndEnd(ctx)}")
                    Text("Tóm tắt sáng: ${Prefs.digestTime(ctx)}")
                }
            }
        }
    }
}
