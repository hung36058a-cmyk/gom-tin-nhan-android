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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.inboxbrain.app.core.Graph
import com.inboxbrain.app.data.db.Conversation
import com.inboxbrain.app.data.db.Message
import com.inboxbrain.app.data.db.TaskItem
import com.inboxbrain.app.domain.TaskType
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThreadScreen(
    convId: Long,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)

    val scope = rememberCoroutineScope()
    var conv by remember(convId) { mutableStateOf<Conversation?>(null) }
    val messages by Graph.repo.observeMessages(convId).collectAsState(initial = emptyList<Message>())
    val openTasks by Graph.repo.observeConvOpenTasks(convId).collectAsState(initial = emptyList<TaskItem>())
    val listState = rememberLazyListState()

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
                            Text(
                                Graph.appName(it.app_pkg),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                actions = {
                    if (openTasks.any { it.type == TaskType.REPLY }) {
                        TextButton(onClick = {
                            scope.launch { Graph.repo.resolveReplyTasksInConv(convId) }
                        }) { Text("Đã trả lời") }
                    }
                },
            )
        }
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().padding(horizontal = 12.dp)) {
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
