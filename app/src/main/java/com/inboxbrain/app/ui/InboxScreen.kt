package com.inboxbrain.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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

    val convs by remember { Graph.repo.observeConversations() }.collectAsState(initial = emptyList<ConvRow>())
    val openTasks by remember { Graph.repo.observeOpenTasks() }.collectAsState(initial = emptyList<TaskItem>())
    var results by remember { mutableStateOf<List<Message>>(emptyList()) }

    LaunchedEffect(q) {
        if (q.isBlank()) {
            results = emptyList()
        } else {
            delay(180)
            results = Graph.repo.search(q)
        }
    }

    val digest = remember(convs, openTasks) {
        val unread = convs.map { it.c }.filter { it.unread_count > 0 }
        DigestBuilder.build(unread, openTasks) { pkg -> Graph.appName(pkg) }
    }

    val appPkgs = remember(convs) { convs.map { it.c.app_pkg }.distinct() }
    val visibleConvs = remember(convs, selectedPkg) {
        if (selectedPkg == null) convs else convs.filter { it.c.app_pkg == selectedPkg }
    }

    val doMarkAllRead: () -> Unit = {
        scope.launch {
            Graph.repo.markAllRead()
            val clearedNoti = NotiCollectorService.clearUnreadStatusBarNotifications(ctx)
            digestExpanded = false
            readAllFeedback = if (clearedNoti > 0) {
                "✓ Đã đọc hết & dọn $clearedNoti thông báo trên thanh trạng thái."
            } else {
                "✓ Đã đánh dấu đọc hết toàn bộ tin nhắn."
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        // Thanh tieu de gon + nut "✓ Doc het" 1 cham ngay goc tren phai
        Row(
            Modifier.fillMaxWidth().padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "Hộp thư",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    if (digest.totalUnreadMessages > 0) "${digest.totalUnreadMessages} tin chưa đọc"
                    else "Tất cả đã đọc",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (digest.totalUnreadMessages > 0) BrandColors.Primary else BrandColors.Muted,
                )
            }
            FilledTonalButton(
                onClick = doMarkAllRead,
                shape = RoundedCornerShape(20.dp),
            ) { Text("✓ Đọc hết") }
        }

        if (!granted) {
            Surface(
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                shape = RoundedCornerShape(14.dp),
                color = BrandColors.DangerSoft,
                border = BorderStroke(1.dp, Color(0xFFFECACA)),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Chưa bật quyền Đọc thông báo nên chưa gom được tin mới.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF991B1B),
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = {
                        ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    }) { Text("Bật ngay") }
                }
            }
        } else if (!diag.listenerConnected) {
            Surface(
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                shape = RoundedCornerShape(14.dp),
                color = BrandColors.AmberSoft,
                border = BorderStroke(1.dp, Color(0xFFFDE68A)),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Dịch vụ đọc thông báo chưa kết nối trên One UI.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF78350F),
                        modifier = Modifier.weight(1f),
                    )
                    FilledTonalButton(onClick = {
                        NotiCollectorService.tryRequestRebind(ctx)
                    }) { Text("Kết nối lại") }
                }
            }
        }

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
            onMarkAllRead = doMarkAllRead,
        )

        Spacer(Modifier.height(10.dp))

        OutlinedTextField(
            value = q,
            onValueChange = { q = it },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = Color.White,
                unfocusedContainerColor = Color.White,
                unfocusedBorderColor = BrandColors.Border,
            ),
            placeholder = { Text("Tìm xuyên app (không cần dấu)...") },
            singleLine = true,
            trailingIcon = {
                if (q.isNotEmpty()) {
                    TextButton(onClick = { q = "" }) { Text("✕") }
                }
            },
        )

        if (q.isBlank() && appPkgs.size > 1) {
            Spacer(Modifier.height(8.dp))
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

        Spacer(Modifier.height(8.dp))

        if (q.isBlank()) {
            if (visibleConvs.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(
                        "Chưa có tin nhắn nào.\nKhi có thông báo mới từ Zalo, Messenger, Telegram, Gmail, SMS... app sẽ tự gom vào đây.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = BrandColors.Muted,
                    )
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 12.dp),
                ) {
                    items(visibleConvs, key = { it.c.id }) { r ->
                        ConversationCard(row = r, onClick = { onOpenConv(r.c.id) })
                    }
                }
            }
        } else {
            if (results.isEmpty()) {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(
                        "Không tìm thấy tin nhắn nào khớp \"$q\"",
                        style = MaterialTheme.typography.bodyMedium,
                        color = BrandColors.Muted,
                    )
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 12.dp),
                ) {
                    items(results, key = { it.id }) { m ->
                        Surface(
                            modifier = Modifier.fillMaxWidth().clickable { onOpenConv(m.conv_id) },
                            shape = RoundedCornerShape(14.dp),
                            color = Color.White,
                            border = BorderStroke(1.dp, BrandColors.Border),
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        "${Graph.appName(m.pkg)} · ${m.sender.orEmpty()}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        TimeFormat.fullTime(m.ts),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = BrandColors.Muted,
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(m.body, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            }
                        }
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
    Surface(
        modifier = Modifier.fillMaxWidth().clickable { onToggle() },
        shape = RoundedCornerShape(16.dp),
        color = Color.White,
        border = BorderStroke(1.dp, BrandColors.Border),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "📋 Tóm tắt hôm nay",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    if (expanded) "Thu gọn ▲" else "Chi tiết ▼",
                    style = MaterialTheme.typography.labelMedium,
                    color = BrandColors.Primary,
                    fontWeight = FontWeight.Medium,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(digest.headline, style = MaterialTheme.typography.bodySmall, color = BrandColors.Muted)
            if (!feedback.isNullOrBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    feedback,
                    style = MaterialTheme.typography.labelMedium,
                    color = BrandColors.Emerald,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            if (expanded) {
                Spacer(Modifier.height(8.dp))
                HorizontalDivider(color = BrandColors.Border)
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
                            Text("✓ Đọc hết")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConversationCard(row: ConvRow, onClick: () -> Unit) {
    val isUnread = row.c.unread_count > 0
    val appLabel = Graph.appName(row.c.app_pkg)
    val avatarColor = BrandColors.appAvatarColor(row.c.app_pkg)
    val avatarLetter = appLabel.firstOrNull()?.uppercase() ?: "?"

    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = Color.White,
        border = BorderStroke(
            width = if (isUnread) 1.2.dp else 1.dp,
            color = if (isUnread) Color(0xFFBFDBFE) else BrandColors.Border,
        ),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier.size(40.dp).clip(CircleShape).background(avatarColor),
                contentAlignment = Alignment.Center,
            ) {
                Text(avatarLetter, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }

            Spacer(Modifier.width(12.dp))

            Column(Modifier.weight(1f)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        row.c.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (isUnread) FontWeight.Bold else FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        TimeFormat.shortTime(row.c.last_ts),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isUnread) BrandColors.Primary else BrandColors.Muted,
                    )
                }

                Spacer(Modifier.height(2.dp))

                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "$appLabel · ${row.preview.orEmpty()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isUnread) BrandColors.Ink else BrandColors.Muted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (row.open_tasks > 0) {
                        Spacer(Modifier.width(6.dp))
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = BrandColors.AmberSoft,
                        ) {
                            Text(
                                "${row.open_tasks} việc",
                                fontSize = 11.sp,
                                color = BrandColors.Amber,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            )
                        }
                    }
                    if (isUnread) {
                        Spacer(Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minWidth = 22.dp, minHeight = 22.dp)
                                .clip(CircleShape)
                                .background(BrandColors.Danger),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                row.c.unread_count.toString(),
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 5.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
