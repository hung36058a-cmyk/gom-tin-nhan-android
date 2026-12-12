package com.inboxbrain.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.inboxbrain.app.collector.NotificationActionCache
import com.inboxbrain.app.core.Graph
import com.inboxbrain.app.core.Prefs
import com.inboxbrain.app.data.db.Conversation
import com.inboxbrain.app.data.db.DraftReply
import com.inboxbrain.app.data.db.Message
import com.inboxbrain.app.data.db.TaskItem
import com.inboxbrain.app.domain.ShopPriceParser
import com.inboxbrain.app.domain.TaskType
import com.inboxbrain.app.llm.PromptBuilder
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThreadScreen(
    convId: Long,
    onBack: () -> Unit,
    onOpenDrafts: () -> Unit,
) {
    BackHandler(onBack = onBack)

    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var conv by remember(convId) { mutableStateOf<Conversation?>(null) }
    val messages by Graph.repo.observeMessages(convId).collectAsState(initial = emptyList<Message>())
    val openTasks by Graph.repo.observeConvOpenTasks(convId).collectAsState(initial = emptyList<TaskItem>())
    val listState = rememberLazyListState()

    var busyAi by remember { mutableStateOf(false) }
    var aiSummary by remember { mutableStateOf<String?>(null) }
    var aiStatusNote by remember { mutableStateOf<String?>(null) }
    var createdDraft by remember { mutableStateOf(false) }

    LaunchedEffect(convId) {
        conv = Graph.repo.getConversation(convId)
        Graph.repo.markConvRead(convId)
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            Graph.repo.markConvRead(convId)
            listState.scrollToItem(messages.size - 1)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    TextButton(onClick = onBack) { Text("←", style = MaterialTheme.typography.titleLarge) }
                },
                title = {
                    Column {
                        Text(
                            conv?.title ?: "Hội thoại",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        conv?.let {
                            val sub = buildString {
                                append(Graph.appName(it.app_pkg))
                                if (it.is_shop) append(" · Shop báo giá")
                            }
                            Text(
                                sub,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                actions = {
                    conv?.let { c ->
                        TextButton(onClick = {
                            if (c.is_shop && ShopPriceParser.isTelegram(c.app_pkg)) {
                                if (!NotificationActionCache.openShop(ctx, c.app_pkg, c.thread_key, c.shop_username)) {
                                    android.widget.Toast.makeText(ctx, "Gắn @bot trong tab Shop để mở đúng cuộc trò chuyện.", android.widget.Toast.LENGTH_LONG).show()
                                }
                            } else NotificationActionCache.openConversation(
                                ctx = ctx,
                                pkg = c.app_pkg,
                                threadKey = c.thread_key,
                                shopUsername = c.shop_username,
                                fallbackCopyText = c.title,
                            )
                        }) { Text(if (c.is_shop) "Mở shop →" else "Mở app →") }
                    }
                },
            )
        }
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().padding(horizontal = 12.dp)) {
            // Thanh tac vu AI & Shop ngay duoi tieu de
            Row(
                Modifier.fillMaxWidth().padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FilledTonalButton(
                    enabled = !busyAi && messages.isNotEmpty(),
                    onClick = {
                        val c = conv ?: return@FilledTonalButton
                        busyAi = true
                        aiStatusNote = "Đang soạn nháp trả lời..."
                        createdDraft = false
                        scope.launch {
                            val style = Prefs.replyStyle(ctx)
                            val zh = Prefs.zhBeta(ctx)
                            val res = Graph.llm.draftReply(c.title, messages, style, zh)
                            val lastIn = messages.lastOrNull { !it.is_outgoing } ?: messages.last()
                            Graph.repo.saveDraft(
                                DraftReply(
                                    conv_id = c.id,
                                    pkg = c.app_pkg,
                                    conv_title = c.title,
                                    thread_key = c.thread_key,
                                    context_preview = lastIn.body.take(140),
                                    draft_text = res.text,
                                    engine_label = res.engineLabel,
                                    tone_label = PromptBuilder.toneLabel(style),
                                    ts = System.currentTimeMillis(),
                                )
                            )
                            busyAi = false
                            createdDraft = true
                            aiStatusNote = buildString {
                                append("Đã tạo nháp (${res.engineLabel}) vào tab Nháp để bạn duyệt.")
                                if (!res.error.isNullOrBlank()) append("\nLưu ý Gemma: ${res.error}")
                            }
                        }
                    },
                ) { Text(if (busyAi) "Đang chạy..." else "✨ Soạn nháp") }

                OutlinedButton(
                    enabled = !busyAi && messages.isNotEmpty(),
                    onClick = {
                        val c = conv ?: return@OutlinedButton
                        busyAi = true
                        aiStatusNote = "Đang tóm tắt hội thoại..."
                        scope.launch {
                            val res = Graph.llm.summarizeConversation(c.title, messages)
                            busyAi = false
                            aiSummary = "${res.engineLabel}:\n${res.text}"
                            aiStatusNote = res.error?.let { "Lưu ý Gemma: $it" }
                        }
                    },
                ) { Text("✨ Tóm tắt") }

                conv?.let { c ->
                    if (ShopPriceParser.isTelegram(c.app_pkg)) {
                        OutlinedButton(onClick = {
                            val next = !c.is_shop
                            scope.launch {
                                Graph.repo.setConversationShop(c.id, next)
                                conv = Graph.repo.getConversation(c.id)
                                aiStatusNote = if (next) {
                                    "Đã chuyển hội thoại này thành Shop báo giá (tab Giá)."
                                } else {
                                    "Đã đưa hội thoại này về Hộp thư cá nhân."
                                }
                            }
                        }) { Text(if (c.is_shop) "Bỏ Shop" else "🏷 Shop giá") }
                    }
                }
            }

            if (aiStatusNote != null) {
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        aiStatusNote!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                    )
                    if (createdDraft) {
                        TextButton(onClick = onOpenDrafts) { Text("Mở Nháp →") }
                    }
                }
            }

            if (aiSummary != null) {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                ) {
                    Column(Modifier.padding(10.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Tóm tắt hội thoại", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                            TextButton(onClick = { aiSummary = null }) { Text("Đóng") }
                        }
                        Text(aiSummary!!, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            if (openTasks.isNotEmpty()) {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                ) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "Việc đã bóc trong hội thoại này:",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        openTasks.take(4).forEach { t ->
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "${TaskType.badge(t.type)} ${TaskType.label(t.type)}: ${t.highlight}",
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                TextButton(onClick = {
                                    scope.launch { Graph.repo.setTaskStatus(t.id, 1) }
                                }) { Text("✓ Xong") }
                            }
                        }
                    }
                }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 8.dp),
            ) {
                items(messages, key = { it.id }) { m ->
                    MessageBubble(m = m, convTitle = conv?.title)
                }
            }
        }
    }
}

@Composable
private fun MessageBubble(m: Message, convTitle: String?) {
    val isOut = m.is_outgoing
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (isOut) Arrangement.End else Arrangement.Start,
    ) {
        Card(
            modifier = Modifier.widthIn(max = 310.dp),
            colors = CardDefaults.cardColors(
                containerColor = if (isOut) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                }
            ),
        ) {
            Column(Modifier.padding(10.dp)) {
                val senderLabel = when {
                    isOut -> "Bạn"
                    !m.sender.isNullOrBlank() && m.sender != convTitle -> m.sender
                    else -> null
                }
                if (senderLabel != null) {
                    Text(
                        senderLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.height(2.dp))
                }
                SelectionContainer {
                    Text(m.body, style = MaterialTheme.typography.bodyMedium)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    TimeFormat.fullTime(m.ts),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.End),
                )
            }
        }
    }
}
