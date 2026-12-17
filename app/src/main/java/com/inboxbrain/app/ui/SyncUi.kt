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
    var menus by remember { mutableStateOf(TelegramReader.menusEnabled()) }
    val status by ShopSync.status.collectAsState()
    val stage by TelegramReader.stage.collectAsState()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        TextButton(onClick = { open = true }) { Text(if (enabled) "Đồng bộ nền · 100 phút" else "Đồng bộ nền · Tắt") }
        Text(status.substringBefore(" · "), style = MaterialTheme.typography.labelSmall)
    }
    if (!open) return
    LaunchedEffect(Unit) { TelegramReader.restore() }
    val problem by TelegramReader.error.collectAsState()
    AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = { open = false },
        title = { Text("Đồng bộ giá") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row {
                    Text("100 phút/lần · Wi-Fi và 4G", Modifier.weight(1f))
                    Switch(enabled, { enabled = it; ShopSync.setEnabled(it) })
                }
                Text(status, style = MaterialTheme.typography.bodySmall)
                Text("Zalo ghi nhận tin bán khi nhận thông báo và cập nhật bảng giá mỗi 100 phút. Tin bị ẩn nội dung có thể bị sót. Android có thể chạy trễ.",
                    style = MaterialTheme.typography.bodySmall)
                Text("Zalo · Bật thông báo và xem trước nội dung. Có thể để im lặng.")
                Text("Telegram · Đọc cả khi mute")
                Text("Phiên Telegram đọc tin bán trên máy, kể cả kho lưu trữ. App gửi /menu, mở danh mục, xem giá rồi quay lại chọn mục khác. Với bàn phím trả lời, tên mục đã chọn cũng hiện trong chat với bot. Bỏ qua nút mua, thanh toán và liên kết ngoài.",
                    style = MaterialTheme.typography.bodySmall)
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text("Dò danh mục và giá của bot shop", Modifier.weight(1f))
                    Switch(menus, { menus = it; TelegramReader.setMenus(it) })
                }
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
