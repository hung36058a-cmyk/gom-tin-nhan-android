package com.inboxbrain.app.ui

import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.runtime.saveable.rememberSaveable
import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.inboxbrain.app.collector.NotiCollectorService
import com.inboxbrain.app.core.AppFilter
import com.inboxbrain.app.core.Graph
import com.inboxbrain.app.core.NotiDiag
import com.inboxbrain.app.core.Prefs
import com.inboxbrain.app.data.db.SeenApp
import com.inboxbrain.app.work.DigestNotifier
import com.inboxbrain.app.llm.ModelStore
import com.inboxbrain.app.domain.ShopLinks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(granted: Boolean, onCheck: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val dbState by Graph.dbState.collectAsState()

    val diag by NotiDiag.state.collectAsState()
    var digestOn by remember { mutableStateOf(Prefs.digestEnabled(ctx)) }
    var canPost by remember { mutableStateOf(DigestNotifier.canPost(ctx)) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                onCheck()
                canPost = DigestNotifier.canPost(ctx)
                status = null
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        canPost = DigestNotifier.canPost(ctx)
    }

    var model by remember { mutableStateOf(if (ModelStore.activeModelPath(ctx) == null)
        "Chưa nạp Gemma. Đang dùng bộ lọc và so sánh giá trên máy." else "Gemma đã sẵn sàng") }
    val modelPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val result = ModelStore.importFromUri(ctx, uri) { model = "Đang nạp $it MB…" }
            model = if (result.isSuccess) "Đã nạp Gemma" else "Không nạp được mô hình."
        }
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 16.dp)
    ) {
        item {
            Text("Cài đặt", style = MaterialTheme.typography.headlineSmall)
        }
        item {
            SettingsCard {
                val connected = granted && diag.listenerConnected
                Text(when {
                    !granted -> "Cần quyền đọc thông báo"
                    connected -> "Đã kết nối · Quét mỗi 100 phút"
                    else -> "Đang chờ kết nối"
                }, style = MaterialTheme.typography.titleMedium,
                    color = if (connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                Text("Zalo cần xem trước thông báo. Telegram đã đăng nhập có thể tắt thông báo.",
                    style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!connected) {
                        Button(onClick = {
                            ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                        }) { Text("Quyền đọc") }
                    }
                    if (granted && !connected) {
                        OutlinedButton(onClick = { NotiCollectorService.tryRequestRebind(ctx) }) { Text("Kết nối lại") }
                    }
                }
            }
        }

        item {
            SettingsCard {
                SettingSwitch("Bản tin Shop lúc 17:00 · Đài Loan", digestOn) { on ->
                    digestOn = on
                    Prefs.setDigestEnabled(ctx, on)
                    com.inboxbrain.app.work.DailyAlarm.schedule(ctx)
                    status = null
                    if (on && Build.VERSION.SDK_INT >= 33 && !DigestNotifier.hasPostPermission(ctx)) {
                        Prefs.markPostPermissionAsked(ctx)
                        askPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
                if (digestOn) {
                    if (!canPost) {
                        Text("Android đang chặn bản tin.", color = MaterialTheme.colorScheme.error)
                        Button(onClick = {
                            val channel = DigestNotifier.channelBlocked(ctx) && DigestNotifier.hasPostPermission(ctx)
                            val action = if (channel) Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS
                                else Settings.ACTION_APP_NOTIFICATION_SETTINGS
                            ctx.startActivity(Intent(action).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                                .putExtra(Settings.EXTRA_CHANNEL_ID, DigestNotifier.CHANNEL_ID))
                        }) { Text("Bật thông báo") }
                    } else {
                        Text("Mỗi ngày một lần, so giá thấp nhất của từng gói tháng với giá hãng theo lượt quét gần nhất. Có thể trễ nếu Android hạn chế báo thức.",
                            style = MaterialTheme.typography.bodySmall)
                        val last = Prefs.lastDigestTs(ctx)
                        if (last > 0) Text("Lần gửi gần nhất · " +
                            java.text.SimpleDateFormat("HH:mm · dd/MM", java.util.Locale.getDefault()).format(java.util.Date(last)),
                            style = MaterialTheme.typography.bodySmall)
                        TextButton(enabled = dbState == Graph.DbState.Ready, onClick = {
                            scope.launch {
                                val sent = runCatching { DigestNotifier.test(ctx) }.getOrDefault(false)
                                status = if (sent) "Đã gửi bản tin thử." else "Chưa gửi được. Hãy kiểm tra quyền thông báo."
                                canPost = DigestNotifier.canPost(ctx)
                            }
                        }) { Text("Gửi thử ngay") }
                        status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
        }

        item { Text("Ứng dụng nhận tin", style = MaterialTheme.typography.titleMedium) }
        items(listOf(ShopLinks.ZALO, ShopLinks.TELEGRAM)) { pkg ->
            var enabled by remember { mutableStateOf(Prefs.isAppEnabled(ctx, pkg)) }
            SettingSwitch(ShopLinks.source(pkg), enabled) {
                enabled = it
                Prefs.setAppEnabled(ctx, pkg, it)
            }
        }
        item {
            SettingsCard {
                Text("AI trên điện thoại", style = MaterialTheme.typography.titleMedium)
                Text(model, style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { modelPicker.launch(arrayOf("*/*")) }) { Text("Nạp Gemma 3 1B (.task)") }
            }
        }
        item {
            TextButton(onClick = { advanced = !advanced }) { Text(if (advanced) "Ẩn nhật ký" else "Kiểm tra kết nối") }
            if (advanced) {
                diag.recentLogs.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                TextButton(onClick = { ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }) {
                    Text("Quản lý quyền đọc")
                }
            }
        }
        item {
            val version = remember(ctx.packageName) {
                @Suppress("DEPRECATION")
                val info = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
                "Phiên bản ${info.versionName} · Build ${info.longVersionCode}"
            }
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(version, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                TextButton(onClick = {
                    val link = Uri.parse("https://github.com/hung36058a-cmyk/gom-tin-nhan-android/releases/latest")
                    try {
                        ctx.startActivity(Intent(Intent.ACTION_VIEW, link))
                    } catch (_: android.content.ActivityNotFoundException) {
                        android.widget.Toast.makeText(ctx, "Không tìm thấy trình duyệt", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }) { Text("Xem bản mới") }
            }
        }
    }
}

@Composable
private fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
    }
}

@Composable
private fun SettingSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f).padding(end = 8.dp), style = MaterialTheme.typography.titleSmall)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
