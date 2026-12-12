package com.inboxbrain.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.inboxbrain.app.core.Graph
import com.inboxbrain.app.data.db.TaskItem
import com.inboxbrain.app.domain.TaskType
import kotlinx.coroutines.launch

@Composable
fun TasksScreen(onOpenConv: (Long) -> Unit) {
    DbGate {
        TasksReady(onOpenConv = onOpenConv)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TasksReady(onOpenConv: (Long) -> Unit) {
    val scope = rememberCoroutineScope()
    val allTasks by Graph.repo.observeVisibleTasks().collectAsState(initial = emptyList<TaskItem>())
    var selectedType by remember { mutableStateOf<String?>(null) }
    var showDone by remember { mutableStateOf(false) }
    var scanNotice by remember { mutableStateOf<String?>(null) }
    var scanning by remember { mutableStateOf(false) }

    val openCount = remember(allTasks) { allTasks.count { it.status == 0 } }
    val filtered = remember(allTasks, selectedType, showDone) {
        allTasks.filter { t ->
            (showDone || t.status == 0) && (selectedType == null || t.type == selectedType)
        }
    }

    val categories = listOf(
        null to "Tất cả",
        TaskType.DEADLINE to "⏰ Lịch/Hạn",
        TaskType.MONEY to "💰 Tiền/CK",
        TaskType.ADDRESS to "📍 Địa chỉ",
        TaskType.ORDER to "📦 Đơn hàng",
        TaskType.REPLY to "💬 Cần trả lời",
    )

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Việc cần làm ($openCount)",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            OutlinedButton(
                enabled = !scanning,
                onClick = {
                    scanning = true
                    scanNotice = null
                    scope.launch {
                        val added = Graph.repo.rescanRecentMessages()
                        scanning = false
                        scanNotice = if (added > 0) {
                            "Đã quét lại tin cũ, tìm thấy thêm $added mục."
                        } else {
                            "Đã kiểm tra tin cũ — chưa có mục mới."
                        }
                    }
                },
            ) { Text(if (scanning) "Đang quét..." else "Quét lại tin cũ") }
        }

        if (scanNotice != null) {
            Text(
                scanNotice!!,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(vertical = 4.dp),
            )
        }

        Spacer(Modifier.height(6.dp))

        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(categories) { (type, label) ->
                val cnt = allTasks.count { (showDone || it.status == 0) && (type == null || it.type == type) }
                FilterChip(
                    selected = selectedType == type,
                    onClick = { selectedType = type },
                    label = { Text("$label ($cnt)") },
                )
            }
            item {
                FilterChip(
                    selected = showDone,
                    onClick = { showDone = !showDone },
                    label = { Text("Hiện đã xong") },
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        if (filtered.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(
                    "Chưa có việc nào trong mục này. Khi có tin nhắn chứa giờ hẹn, số tiền, địa chỉ, mã đơn hoặc câu hỏi, app sẽ tự bóc ra đây.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(filtered, key = { it.id }) { t ->
                    TaskCard(
                        task = t,
                        onDone = { scope.launch { Graph.repo.setTaskStatus(t.id, 1) } },
                        onReopen = { scope.launch { Graph.repo.setTaskStatus(t.id, 0) } },
                        onDismiss = { scope.launch { Graph.repo.setTaskStatus(t.id, 2) } },
                        onOpenConv = { onOpenConv(t.conv_id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun TaskCard(
    task: TaskItem,
    onDone: () -> Unit,
    onReopen: () -> Unit,
    onDismiss: () -> Unit,
    onOpenConv: () -> Unit,
) {
    val isDone = task.status == 1
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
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
                    "${TaskType.badge(task.type)} ${TaskType.label(task.type)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    TimeFormat.fullTime(task.ts),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(4.dp))

            Text(
                task.highlight,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                textDecoration = if (isDone) TextDecoration.LineThrough else TextDecoration.None,
            )

            Spacer(Modifier.height(2.dp))

            Text(
                "${Graph.appName(task.pkg)} · ${task.conv_title}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            if (task.snippet.isNotBlank() && task.snippet != task.highlight) {
                Spacer(Modifier.height(4.dp))
                Text(
                    task.snippet,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(Modifier.height(6.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!isDone) {
                    FilledTonalButton(onClick = onDone) { Text("✓ Xong") }
                    TextButton(onClick = onDismiss) { Text("Bỏ qua") }
                } else {
                    OutlinedButton(onClick = onReopen) { Text("Mở lại") }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onOpenConv) { Text("Xem tin →") }
            }
        }
    }
}
