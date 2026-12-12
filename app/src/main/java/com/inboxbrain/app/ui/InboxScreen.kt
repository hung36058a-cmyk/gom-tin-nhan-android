package com.inboxbrain.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.inboxbrain.app.collector.NotiCollectorService
import com.inboxbrain.app.core.Graph
import com.inboxbrain.app.core.NotiDiag
import com.inboxbrain.app.data.db.ConvRow
import com.inboxbrain.app.data.db.Message
import com.inboxbrain.app.data.db.TaskItem
import com.inboxbrain.app.domain.DigestBuilder
import com.inboxbrain.app.domain.DigestSummary
import com.inboxbrain.app.domain.TaskType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun DbGate(content: @Composable () -> Unit) {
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

        Graph.DbState.Ready -> content()
    }
}

@Composable
fun InboxScreen(
    granted: Boolean,
    onOpenConv: (Long) -> Unit,
    onOpenTasks: () -> Unit,
) {
    DbGate {
        InboxReady(granted = granted, onOpenConv = onOpenConv, onOpenTasks = onOpenTasks)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InboxReady(
    granted: Boolean,
    onOpenConv: (Long) -> Unit,
    onOpenTasks: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val diag by NotiDiag.state.collectAsState()
    var q by remember { mutableStateOf("") }
    var selectedPkg by remember { mutableStateOf<String?>(null) }
    var digestExpanded by remember { mutableStateOf(false) }
    var readAllFeedback by remember { mutableStateOf<String?>(null) }

    val convs by Graph.repo.observeConversations().collectAsState(initial = emptyList<ConvRow>())
    val openTasks by Graph.repo.observeOpenTasks().collectAsState(initial = emptyList<TaskItem>())
    var results by remember { mutableStateOf<List<Message>>(emptyList()) }

    var searching by remember { mutableStateOf(false) }

    LaunchedEffect(q) {
        if (q.isBlank()) {
            results = emptyList()
            searching = false
        } else {
            searching = true
            delay(180)
            results = Graph.repo.search(q)
            searching = false
        }
    }

    val digest = remember(convs, openTasks) {
        val unread = convs.map { it.c }.filter { it.unread_count > 0 }
        DigestBuilder.build(unread, openTasks) { pkg -> Graph.appName(pkg) }
    }

    val appPkgs = remember(convs) {
        convs.map { it.c.app_pkg }.distinct()
    }

    val visibleConvs = remember(convs, selectedPkg) {
        if (selectedPkg == null) convs else convs.filter { it.c.app_pkg == selectedPkg }
    }

    Column(Modifier.fillMaxSize()) {
        if (!granted) {
            Card(
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Chưa bật quyền Đọc thông báo nên chưa gom được tin mới.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    Button(onClick = {
                        ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    }) { Text("Bật ngay") }
                }
            }
        } else if (!diag.listenerConnected) {
            Card(
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Dịch vụ đọc thông báo chưa kết nối (thường gặp trên One UI sau khi cài lại).",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    FilledTonalButton(onClick = {
                        NotiCollectorService.tryRequestRebind(ctx)
                    }) { Text("Kết nối lại") }
                }
            }
        }

        // The Tom tat hom nay (co the mo rong/thu gon)
        DigestCard(
            digest = digest,
            expanded = digestExpanded,
            feedback = readAllFeedback,
            onToggle = {
                digestExpanded = !digestExpanded
                readAllFeedback = null
            },
            onOpenTasks = onOpenTasks,
            onOpenConv = onOpenConv,
            onMarkAllRead = {
                scope.launch {
                    Graph.repo.markAllRead()
                    val clearedNoti = NotiCollectorService.clearUnreadStatusBarNotifications(ctx)
                    digestExpanded = false
                    readAllFeedback = if (clearedNoti > 0) {
                        "✓ Đã đánh dấu đọc hết & dọn $clearedNoti thông báo trên thanh trạng thái."
                    } else {
                        "✓ Đã đánh dấu đã đọc hết toàn bộ tin nhắn."
                    }
                }
            },
        )

        Spacer(Modifier.height(8.dp))

        OutlinedTextField(
            value = q,
            onValueChange = { q = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Tìm xuyên app (không cần dấu)") },
            singleLine = true,
            trailingIcon = {
                if (q.isNotEmpty()) {
                    TextButton(onClick = { q = "" }) { Text("✕") }
                }
            },
        )

        // Chip loc theo app khi khong tim kiem
        if (q.isBlank() && appPkgs.size > 1) {
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    FilterChip(
                        selected = selectedPkg == null,
                        onClick = { selectedPkg = null },
                        label = { Text("Tất cả (${convs.size})") },
                    )
                }
                items(appPkgs) { pkg ->
                    val count = convs.count { it.c.app_pkg == pkg }
                    FilterChip(
                        selected = selectedPkg == pkg,
                        onClick = { selectedPkg = if (selectedPkg == pkg) null else pkg },
                        label = { Text("${Graph.appName(pkg)} ($count)") },
                    )
                }
            }
        }

        Spacer(Modifier.height(4.dp))

        if (q.isBlank()) {
            if (visibleConvs.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(
                        "Chưa có tin nhắn nào. Khi có thông báo mới từ Zalo, Messenger, Gmail, SMS... app sẽ tự gom vào đây.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(visibleConvs, key = { it.c.id }) { r ->
                        ConversationItem(row = r, onClick = { onOpenConv(r.c.id) })
                        HorizontalDivider()
                    }
                }
            }
        } else {
            if (results.isEmpty()) {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(
                        "Không tìm thấy tin nhắn nào khớp \"$q\"",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(results, key = { it.id }) { m ->
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clickable { onOpenConv(m.conv_id) }
                                .padding(vertical = 8.dp)
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    "${Graph.appName(m.pkg)} · ${m.sender.orEmpty()}",
                                    style = MaterialTheme.typography.titleSmall,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    TimeFormat.fullTime(m.ts),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(m.body, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

@Composable
private fun DigestCard(
    digest: DigestSummary,
    expanded: Boolean,
    feedback: String?,
    onToggle: () -> Unit,
    onOpenTasks: () -> Unit,
    onOpenConv: (Long) -> Unit,
    onMarkAllRead: () -> Unit,
) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth().clickable { onToggle() },
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Tóm tắt hôm nay",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    if (expanded) "Thu gọn ▲" else "Chi tiết ▼",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(digest.headline, style = MaterialTheme.typography.bodySmall)
            if (!feedback.isNullOrBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    feedback,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            if (expanded) {
                Spacer(Modifier.height(8.dp))
                HorizontalDivider()
                Spacer(Modifier.height(8.dp))

                if (digest.actionTasks.isNotEmpty()) {
                    Text(
                        "Việc nổi bật (${digest.actionTasks.size}):",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    digest.actionTasks.take(3).forEach { t ->
                        Text(
                            "${TaskType.badge(t.type)} [${Graph.appName(t.pkg)}] ${t.conv_title}: ${t.highlight}",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenConv(t.conv_id) }
                                .padding(vertical = 3.dp),
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                }

                if (digest.replyTasks.isNotEmpty()) {
                    Text(
                        "Tin hỏi chờ trả lời (${digest.replyTasks.size}):",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    digest.replyTasks.take(3).forEach { t ->
                        Text(
                            "💬 [${Graph.appName(t.pkg)}] ${t.conv_title}: ${t.highlight}",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenConv(t.conv_id) }
                                .padding(vertical = 3.dp),
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (digest.actionTasks.isNotEmpty() || digest.replyTasks.isNotEmpty()) {
                        FilledTonalButton(onClick = onOpenTasks) {
                            Text("Mở Việc cần làm")
                        }
                    }
                    if (digest.totalUnreadMessages > 0) {
                        TextButton(onClick = onMarkAllRead) {
                            Text("Đánh dấu đã đọc hết")
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConversationItem(row: ConvRow, onClick: () -> Unit) {
    val isUnread = row.c.unread_count > 0
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "${Graph.appName(row.c.app_pkg)} · ${row.c.title}",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (isUnread) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                TimeFormat.shortTime(row.c.last_ts),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(3.dp))
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                row.preview.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = if (isUnread) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (row.open_tasks > 0) {
                Spacer(Modifier.width(6.dp))
                SuggestionChip(
                    onClick = onClick,
                    label = { Text("${row.open_tasks} việc", fontSize = 11.sp) },
                )
            }
            if (isUnread) {
                Spacer(Modifier.width(6.dp))
                Badge { Text(row.c.unread_count.toString()) }
            }
        }
    }
}
