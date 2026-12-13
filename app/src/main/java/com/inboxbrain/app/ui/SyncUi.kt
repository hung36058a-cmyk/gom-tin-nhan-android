package com.inboxbrain.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.inboxbrain.app.collector.TelegramDismissal
import com.inboxbrain.app.core.Graph
import com.inboxbrain.app.core.Prefs
import com.inboxbrain.app.data.db.Conversation
import com.inboxbrain.app.domain.ShopLinks
import com.inboxbrain.app.work.ShopSync
import com.inboxbrain.app.work.TelegramReader
import kotlinx.coroutines.launch

@Composable
internal fun SyncUi(shops: List<Conversation>) {
    val ctx = LocalContext.current
    var open by remember { mutableStateOf(false) }
    var enabled by remember { mutableStateOf(ShopSync.enabled()) }
    val status by ShopSync.status.collectAsState()
    val stage by TelegramReader.stage.collectAsState()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        TextButton(onClick = { open = true }) { Text(if (enabled) "Đồng bộ nền · 15 phút" else "Đồng bộ nền · Tắt") }
        TextButton(onClick = { Graph.scope.launch { ShopSync.refresh() } },
            enabled = status != "Đang cập nhật…") { Text("Cập nhật ngay") }
    }
    if (!open) return
    LaunchedEffect(Unit) { TelegramReader.restore() }
    val problem by TelegramReader.error.collectAsState()
    val keys = shops.filter { it.is_shop && it.app_pkg == ShopLinks.ZALO &&
        it.thread_key.startsWith("export:") && it.title.startsWith("Cộng đồng: ") }
        .mapNotNull { TelegramDismissal.key(it.app_pkg, it.title) }.toSet()
    var hidden by remember { mutableStateOf(Prefs.hiddenTelegramChats(ctx)) }
    AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = { open = false },
        title = { Text("Đồng bộ giá") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row {
                    Text("15 phút/lần · Wi-Fi và 4G", Modifier.weight(1f))
                    Switch(enabled, { enabled = it; ShopSync.setEnabled(it) })
                }
                Text(status, style = MaterialTheme.typography.bodySmall)
                Text("Android có thể trì hoãn. ${shops.count { ShopSync.page(it) != null }} trang web đã lưu. Giá cũ vẫn còn khi trang lỗi.",
                    style = MaterialTheme.typography.bodySmall)
                Text("Zalo · ${keys.count { it in hidden }}/${keys.size} nhóm ẩn sau khi lưu")
                Text("Bật thông báo nhóm và xem trước nội dung. Chọn chế độ im lặng trên máy. Nhóm trùng tên dùng chung lựa chọn.",
                    style = MaterialTheme.typography.bodySmall)
                if (keys.isNotEmpty()) {
                    val all = hidden.containsAll(keys)
                    TextButton(onClick = {
                        hidden = if (all) hidden - keys else hidden + keys
                        Prefs.setHiddenTelegramChats(ctx, hidden)
                    }) { Text(if (all) "Bỏ ẩn các nhóm đã nhập" else "Ẩn nhóm Zalo đã nhập sau khi lưu") }
                }
                Text("Telegram · Đọc cả khi mute")
                Text("Phiên đăng nhập Telegram trên máy có quyền truy cập tài khoản. Chỉ quét giá bot và kênh công khai đã nhập bằng JSON, kể cả trong kho lưu trữ. Không gửi tin, không đánh dấu đã đọc.",
                    style = MaterialTheme.typography.bodySmall)
                when (stage) {
                    "ready" -> Text("Đã kết nối Telegram")
                    "wait" -> Text("Đang kết nối…")
                    "unsupported" -> Text("Telegram yêu cầu bước xác minh chưa hỗ trợ.")
                    else -> {
                        var id by remember { mutableStateOf("") }
                        var secret by remember(stage) { mutableStateOf("") }
                        if (stage == "off") {
                            TextButton(onClick = {
                                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://my.telegram.org/apps")))
                            }) { Text("Lấy API ID và API hash") }
                            OutlinedTextField(id, { id = it }, label = { Text("API ID") }, singleLine = true)
                        }
                        val label = when (stage) {
                            "phone" -> "Số điện thoại kèm mã quốc gia"
                            "code" -> "Mã Telegram gửi"
                            "password" -> "Mật khẩu hai bước"
                            else -> "API hash"
                        }
                        OutlinedTextField(secret, { secret = it }, label = { Text(label) }, singleLine = true,
                            visualTransformation = if (stage == "phone") VisualTransformation.None else PasswordVisualTransformation())
                        Button(onClick = { TelegramReader.submit(id, secret); secret = "" },
                            enabled = secret.isNotBlank()) { Text("Tiếp tục") }
                    }
                }
                if (problem.isNotBlank()) Text(problem, color = MaterialTheme.colorScheme.error)
                if (stage != "off") TextButton(onClick = { TelegramReader.logout() }) { Text("Ngắt phiên trên app này") }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text("Xong") } }
    )
}
