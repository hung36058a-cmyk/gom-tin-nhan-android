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
import com.inboxbrain.app.work.DigestScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class AppToggleItem(
    val pkg: String,
    val label: String,
    val isDefault: Boolean,
    val notiCount: Int,
)

@Composable
fun SettingsScreen(granted: Boolean, onCheck: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val dbState by Graph.dbState.collectAsState()

    val seenApps by if (dbState == Graph.DbState.Ready) {
        remember { Graph.repo.observeSeenApps() }.collectAsState(initial = emptyList<SeenApp>())
    } else {
        remember { mutableStateOf(emptyList<SeenApp>()) }
    }
    val diag by NotiDiag.state.collectAsState()
    var digestOn by remember { mutableStateOf(Prefs.digestEnabled(ctx)) }
    var allowAll by remember { mutableStateOf(Prefs.allowAllApps(ctx)) }
    var canPost by remember { mutableStateOf(DigestNotifier.canPost(ctx)) }
    var moreApps by rememberSaveable { mutableStateOf(false) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf<String?>(null) }
    var scanStatus by remember { mutableStateOf<String?>(null) }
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

    var appItems by remember { mutableStateOf<List<AppToggleItem>>(emptyList()) }
    LaunchedEffect(seenApps, allowAll) {
        appItems = withContext(Dispatchers.IO) {
            val seenMap = seenApps.associateBy { it.pkg }
            val pm = ctx.packageManager
            val installedDefaults = AppFilter.DEFAULT_ALLOWED_PACKAGES.filter { pkg ->
                seenMap.containsKey(pkg) || try {
                    pm.getApplicationInfo(pkg, 0)
                    true
                } catch (_: Exception) {
                    false
                }
            }
            val allPkgs = (listOf("com.zing.zalo", "com.facebook.orca") + installedDefaults + seenApps.map { it.pkg }).distinct()
            allPkgs.map { pkg ->
                val seen = seenMap[pkg]
                AppToggleItem(
                    pkg = pkg,
                    label = seen?.label?.takeIf { it.isNotBlank() && it != pkg } ?: AppFilter.friendlyName(pkg) ?: Graph.appName(pkg),
                    isDefault = AppFilter.isDefaultAllowed(pkg),
                    notiCount = seen?.noti_count ?: 0,
                )
            }.sortedWith(
                compareByDescending<AppToggleItem> { Prefs.isAppEnabled(ctx, it.pkg) }
                    .thenByDescending { it.isDefault }
                    .thenByDescending { it.notiCount }
                    .thenBy { it.label.lowercase() }
            )
        }
    }

    val mainApps = listOf("com.zing.zalo", "com.facebook.orca", "com.facebook.mlite")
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
                    connected -> "Đang gom tin nhắn"
                    else -> "Đang chờ kết nối"
                }, style = MaterialTheme.typography.titleMedium,
                    color = if (connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                Text("Để gom đủ tin nhóm, bật thông báo và xem trước nội dung trong từng ứng dụng. Có thể để im lặng.",
                    style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!connected) {
                        Button(onClick = {
                            ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                        }) { Text("Quyền đọc") }
                    }
                    if (granted) {
                        OutlinedButton(onClick = {
                            val count = NotiCollectorService.rescanChats()
                            if (count == null) NotiCollectorService.tryRequestRebind(ctx)
                            scanStatus = if (count == null) "Đang yêu cầu kết nối lại…"
                                else "Đã kiểm tra $count thông báo Zalo và Messenger còn trên máy."
                        }) { Text(if (connected) "Quét lại tin nhóm" else "Kết nối lại") }
                    }
                }
                scanStatus?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }

        item {
            SettingsCard {
                SettingSwitch("Bản tin mỗi 1 giờ 15 phút", digestOn) { on ->
                    digestOn = on
                    Prefs.setDigestEnabled(ctx, on)
                    DigestScheduler.scheduleNext(ctx)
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
                        Text("Đếm tin chưa đọc theo ứng dụng, kể cả khi đã đọc hết. Android có thể gửi trễ khi tiết kiệm pin.",
                            style = MaterialTheme.typography.bodySmall)
                        val last = Prefs.lastDigestTs(ctx)
                        if (last > 0) Text("Lần gửi gần nhất · " +
                            java.text.SimpleDateFormat("HH:mm · dd/MM", java.util.Locale.getDefault()).format(java.util.Date(last)),
                            style = MaterialTheme.typography.bodySmall)
                        TextButton(enabled = dbState == Graph.DbState.Ready, onClick = {
                            scope.launch {
                                val sent = runCatching { DigestNotifier.postDigest(ctx, test = true) }.getOrDefault(false)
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
        items(appItems.filter { it.pkg in mainApps }.sortedBy { mainApps.indexOf(it.pkg) }, key = { it.pkg }) { app ->
            AppSwitch(app, revision) { revision++ }
        }
        item {
            TextButton(onClick = { moreApps = !moreApps }) {
                Text(if (moreApps) "Thu gọn ứng dụng" else "Các ứng dụng khác")
            }
        }
        if (moreApps) {
            item {
                SettingSwitch("Nhận tin từ ứng dụng ngoài danh sách mặc định", allowAll) {
                    allowAll = it
                    Prefs.setAllowAllApps(ctx, it)
                    revision++
                }
                Text("Chỉ nhận thông báo có dấu hiệu tin nhắn hoặc email. Lựa chọn riêng từng app được ưu tiên.",
                    style = MaterialTheme.typography.bodySmall)
            }
            items(appItems.filter { it.pkg !in mainApps }, key = { it.pkg }) { app ->
                AppSwitch(app, revision) { revision++ }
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
private fun AppSwitch(app: AppToggleItem, revision: Int, changed: () -> Unit) {
    val ctx = LocalContext.current
    val enabled = remember(app.pkg, revision) { Prefs.isAppEnabled(ctx, app.pkg) }
    SettingSwitch(app.label, enabled) { on ->
        Prefs.setAppEnabled(ctx, app.pkg, on)
        if (on && app.pkg in listOf("com.zing.zalo", "com.facebook.orca", "com.facebook.mlite")) {
            NotiCollectorService.rescanChats()
        }
        changed()
    }
}

@Composable
private fun SettingSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f).padding(end = 8.dp), style = MaterialTheme.typography.titleSmall)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
