package com.inboxbrain.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.inboxbrain.app.collector.NotificationActionCache
import com.inboxbrain.app.core.Graph
import com.inboxbrain.app.data.db.DraftReply
import kotlinx.coroutines.launch

@Composable
fun DraftsScreen(onOpenConv: (Long) -> Unit) {
    DbGate {
        DraftsReady(onOpenConv = onOpenConv)
    }
}

@Composable
private fun DraftsReady(onOpenConv: (Long) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val drafts by Graph.repo.observeVisibleDrafts().collectAsState(initial = emptyList<DraftReply>())
    var statusBanner by remember { mutableStateOf<String?>(null) }

    val pendingCount = remember(drafts) { drafts.count { it.status == 0 } }

    Column(Modifier.fillMaxSize()) {
        Text(
            "Hàng chờ duyệt ($pendingCount)",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        Text(
            "AI chỉ soạn nháp sẵn, KHÔNG bao giờ tự gửi. Bạn xem sửa rồi bấm \"Duyệt & Gửi\" mới gửi đi.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (statusBanner != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                statusBanner!!,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        Spacer(Modifier.height(8.dp))

        if (drafts.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(
                    "Chưa có nháp nào chờ duyệt.\nMở bất kỳ cuộc hội thoại nào ở Hộp thư rồi bấm \"✨ Soạn nháp\" — bản nháp sẽ xuất hiện tại đây để bạn kiểm tra trước khi gửi.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(drafts, key = { it.id }) { draft ->
                    DraftCard(
                        draft = draft,
                        onApproveAndSend = { editedText ->
                            scope.launch {
                                Graph.repo.updateDraftText(draft.id, editedText)
                                val quickSent = NotificationActionCache.sendApprovedReply(
                                    ctx = ctx,
                                    threadKey = draft.thread_key,
                                    replyText = editedText,
                                )
                                Graph.repo.setDraftStatus(draft.id, 1)
                                Graph.repo.resolveReplyTasksInConv(draft.conv_id)
                                if (quickSent) {
                                    statusBanner = "Đã gửi trả lời trực tiếp cho ${draft.conv_title}!"
                                } else {
                                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("inboxbrain_draft", editedText))
                                    val openMsg = NotificationActionCache.openConversation(
                                        ctx = ctx,
                                        pkg = draft.pkg,
                                        threadKey = draft.thread_key,
                                        fallbackCopyText = editedText,
                                    )
                                    statusBanner = "Đã chép nháp vào bộ nhớ tạm & mở ${Graph.appName(draft.pkg)} để bạn dán gửi ($openMsg)"
                                }
                            }
                        },
                        onCopy = { editedText ->
                            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("inboxbrain_draft", editedText))
                            statusBanner = "Đã chép câu trả lời vào bộ nhớ tạm."
                        },
                        onDiscard = {
                            scope.launch { Graph.repo.setDraftStatus(draft.id, 2) }
                        },
                        onOpenConv = { onOpenConv(draft.conv_id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun DraftCard(
    draft: DraftReply,
    onApproveAndSend: (String) -> Unit,
    onCopy: (String) -> Unit,
    onDiscard: () -> Unit,
    onOpenConv: () -> Unit,
) {
    var text by remember(draft.id, draft.draft_text) { mutableStateOf(draft.draft_text) }
    val isPending = draft.status == 0
    val hasQuick = remember(draft.thread_key) { NotificationActionCache.hasQuickReply(draft.thread_key) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = Color.White,
        border = BorderStroke(1.dp, BrandColors.Border),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "${Graph.appName(draft.pkg)} · ${draft.conv_title}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    TimeFormat.fullTime(draft.ts),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Text(
                "${draft.engine_label} · Giọng: ${draft.tone_label}" +
                    if (!isPending) " · ✓ Đã duyệt" else "",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )

            if (draft.context_preview.isNotBlank()) {
                Text(
                    "Trả lời tin: \"${draft.context_preview}\"",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Nội dung nháp (bấm để sửa)") },
                minLines = 2,
                maxLines = 5,
            )

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (isPending) {
                    Button(
                        enabled = text.isNotBlank(),
                        onClick = { onApproveAndSend(text.trim()) },
                    ) {
                        Text(if (hasQuick) "✓ Duyệt & Gửi" else "✓ Duyệt & Mở app")
                    }
                    OutlinedButton(onClick = { onCopy(text.trim()) }) { Text("Chép") }
                    TextButton(onClick = onDiscard) { Text("Bỏ") }
                } else {
                    OutlinedButton(onClick = { onCopy(text.trim()) }) { Text("Chép lại") }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onOpenConv) { Text("Xem tin →") }
                }
            }
        }
    }
}
