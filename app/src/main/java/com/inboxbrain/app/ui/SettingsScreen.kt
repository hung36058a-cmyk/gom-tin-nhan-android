package com.inboxbrain.app.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.inboxbrain.app.collector.NotiCollectorService
import com.inboxbrain.app.core.AppFilter
import com.inboxbrain.app.core.Graph
import com.inboxbrain.app.core.NotiDiag
import com.inboxbrain.app.core.Prefs
import com.inboxbrain.app.data.db.SeenApp
import com.inboxbrain.app.data.db.SelfName
import com.inboxbrain.app.llm.ModelStore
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

    var candidates by remember { mutableStateOf<List<SelfName>>(emptyList()) }
    val seenApps by if (dbState == Graph.DbState.Ready) {
        Graph.repo.observeSeenApps().collectAsState(initial = emptyList<SeenApp>())
    } else {
        remember { mutableStateOf(emptyList<SeenApp>()) }
    }

    LaunchedEffect(dbState) {
        if (dbState == Graph.DbState.Ready) {
            candidates = Graph.repo.selfCandidates()
        }
    }

    var replyStyle by remember { mutableIntStateOf(Prefs.replyStyle(ctx)) }
    var zhBeta by remember { mutableStateOf(Prefs.zhBeta(ctx)) }
    var digestOn by remember { mutableStateOf(Prefs.digestEnabled(ctx)) }
    var allowAll by remember { mutableStateOf(Prefs.allowAllApps(ctx)) }
    val diag by NotiDiag.state.collectAsState()
    var hasPostNoti by remember { mutableStateOf(DigestNotifier.hasPostPermission(ctx)) }
    var digestStatus by remember { mutableStateOf<String?>(null) }
    var purgeStatus by remember { mutableStateOf<String?>(null) }
    var demoStatus by remember { mutableStateOf<String?>(null) }
    var chosenSelfVersion by remember { mutableIntStateOf(0) }
    var appToggleVersion by remember { mutableIntStateOf(0) }

    // Trang thai AI Gemma-3-1B (P3)
    var modelSizeMb by remember { mutableLongStateOf(ModelStore.activeModelSizeMb(ctx)) }
    var modelStatus by remember { mutableStateOf<String?>(null) }
    var importingModel by remember { mutableStateOf(false) }

    val notiPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { ok ->
        hasPostNoti = ok || DigestNotifier.hasPostPermission(ctx)
        digestStatus = if (hasPostNoti) "Đã cấp quyền gửi thông báo tóm tắt!" else "Bạn chưa cấp quyền thông báo."
    }

    val modelPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            importingModel = true
            modelStatus = "Đang chép file model Gemma vào bộ nhớ app..."
            scope.launch {
                val res = ModelStore.importFromUri(ctx, uri) { mb ->
                    modelStatus = "Đang chép model... ${mb} MB"
                }
                importingModel = false
                if (res.isSuccess) {
                    modelSizeMb = ModelStore.activeModelSizeMb(ctx)
                    modelStatus = "Đã nạp Gemma-3-1B (${modelSizeMb} MB)! Giờ bấm \"✨ Soạn nháp\" hoặc \"✨ Tóm tắt\" trong hội thoại là chạy AI thật trên máy."
                } else {
                    modelStatus = "Không nạp được file: ${res.exceptionOrNull()?.message}"
                }
            }
        }
    }

    // Quet PackageManager tren Dispatchers.IO -> KHONG BAO GIO gay lag khung hinh khi chuyen sang Cai dat!
    var appItems by remember { mutableStateOf<List<AppToggleItem>>(emptyList()) }
    LaunchedEffect(seenApps) {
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
            val allPkgs = (installedDefaults + seenApps.map { it.pkg }).distinct()
            allPkgs.map { pkg ->
                val seen = seenMap[pkg]
                AppToggleItem(
                    pkg = pkg,
                    label = seen?.label?.takeIf { it.isNotBlank() && it != pkg } ?: Graph.appName(pkg),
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

    val byPkg = remember(candidates) { candidates.groupBy { it.pkg } }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 16.dp),
    ) {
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
        // Gop lam 1 the duy nhat rong het man hinh: Trang thai bat thong bao + meo One UI Android 13
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = if (granted && diag.listenerConnected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.errorContainer
                    }
                )
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "Trạng thái bắt thông báo",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    val connLine = when {
                        !granted -> "✕ Chưa cấp quyền Đọc thông báo nên app chưa gom được tin mới. Nếu Samsung báo \"Cài đặt bị hạn chế\", hãy mở Thông tin ứng dụng → dấu ⋮ góc trên → Cho phép cài đặt bị hạn chế."
                        diag.listenerConnected -> "✓ Dịch vụ ĐANG KẾT NỐI · Đã nhận ${diag.rawReceived} thông báo thô · Đã lưu ${diag.savedCount} tin."
                        else -> "⚠ Đã có quyền nhưng One UI chưa kích hoạt dịch vụ — bấm \"Kết nối lại\" hoặc tắt rồi bật lại quyền trong Cài đặt Android."
                    }
                    Text(connLine, style = MaterialTheme.typography.bodySmall)

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(onClick = {
                            ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                        }) { Text(if (granted) "Quyền thông báo" else "Bật quyền ngay") }
                        OutlinedButton(onClick = {
                            onCheck()
                            NotiCollectorService.tryRequestRebind(ctx)
                        }) { Text("Kết nối lại") }
                    }

                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Nhận tin nhắn từ cả app khác", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(
                                "Vẫn lọc trình phát nhạc, cuộc gọi và thông báo hệ thống. App khác cần có dấu hiệu tin nhắn hoặc email.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Switch(
                            checked = allowAll,
                            onCheckedChange = {
                                allowAll = it
                                Prefs.setAllowAllApps(ctx, it)
                                appToggleVersion++
                            },
                        )
                    }

                    if (diag.recentLogs.isNotEmpty()) {
                        HorizontalDivider()
                        Text("Nhật ký bắt thông báo gần nhất:", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                        diag.recentLogs.take(6).forEach { line ->
                            Text(line, style = MaterialTheme.typography.bodySmall)
                        }
                    }

                    if (!diag.lastError.isNullOrBlank()) {
                        HorizontalDivider()
                        Text("Lỗi gần nhất: ${diag.lastError!!.take(220)}", style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(onClick = {
                            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("inboxbrain_noti_err", diag.lastError))
                        }) { Text("Chép lỗi") }
                    }
                }
            }
        }

        // 0) P3: AI Gemma-3-1B on-device (chay process :llm rieng)
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "AI trên máy — Gemma-3-1B (process :llm riêng)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    val stateText = if (modelSizeMb > 0L) {
                        "✓ Đã sẵn sàng (${modelSizeMb} MB) · Chạy 100% offline trên máy, không gửi dữ liệu lên mạng."
                    } else {
                        "Chưa nạp file model (~530MB). Hiện app vẫn dùng chế độ Nháp nhanh để bạn thử tab Nháp ngay. Muốn bật AI Gemma-3-1B thật: tải file gemma3-1b-it-int4.task rồi bấm \"Chọn file .task\" bên dưới."
                    }
                    Text(stateText, style = MaterialTheme.typography.bodySmall)

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(
                            enabled = !importingModel,
                            onClick = { modelPickerLauncher.launch(arrayOf("*/*")) },
                        ) { Text(if (importingModel) "Đang chép..." else "Chọn file .task") }

                        OutlinedButton(onClick = {
                            try {
                                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(ModelStore.HF_MODEL_URL)))
                            } catch (_: Exception) {}
                        }) { Text("Tải Gemma-3-1B") }
                    }

                    if (modelSizeMb > 0L) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TextButton(onClick = {
                                scope.launch {
                                    Graph.llm.unload()
                                    modelStatus = "Đã giải phóng RAM của tiến trình AI (:llm)."
                                }
                            }) { Text("Giải phóng RAM AI") }

                            TextButton(onClick = {
                                scope.launch {
                                    Graph.llm.unload()
                                    ModelStore.deleteModel(ctx)
                                    modelSizeMb = 0L
                                    modelStatus = "Đã xóa file model khỏi máy."
                                }
                            }) { Text("Xóa model") }
                        }
                    }

                    if (modelStatus != null) {
                        Text(
                            modelStatus!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }

        // Nut test nhanh (sieu tien khi chay tren gia lap laptop!)
        item {
            OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Test nhanh (tiện cho giả lập trên laptop)", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Tạo sẵn 6 tin mẫu (Zalo lịch họp, Messenger chuyển khoản, đơn hàng & 3 shop Telegram báo giá ChatGPT/Claude/Cursor) để thử hết mọi tab ngay.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            enabled = dbState == Graph.DbState.Ready,
                            onClick = {
                                scope.launch {
                                    Graph.repo.seedDemoData()
                                    demoStatus = "Đã tạo 6 tin mẫu! Qua tab Hộp thư, Việc và Giá xem thử nhé."
                                }
                            },
                        ) { Text("Tạo dữ liệu mẫu") }

                        OutlinedButton(
                            enabled = dbState == Graph.DbState.Ready,
                            onClick = {
                                scope.launch {
                                    Graph.repo.clearDemoData()
                                    demoStatus = "Đã xóa sạch dữ liệu mẫu."
                                }
                            },
                        ) { Text("Xóa dữ liệu mẫu") }
                    }
                    if (demoStatus != null) {
                        Text(demoStatus!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }

        // 1) Tom tat sang 7:30
        item {
            OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Thông báo tóm tắt sáng (${Prefs.digestTime(ctx)})", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Mỗi sáng 7:30 bắn 1 thông báo gọn: tin chưa đọc, việc mới bóc và tin chờ trả lời.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Switch(
                            checked = digestOn,
                            onCheckedChange = {
                                digestOn = it
                                Prefs.setDigestEnabled(ctx, it)
                                DigestScheduler.scheduleNext(ctx)
                            },
                        )
                    }

                    if (!hasPostNoti && Build.VERSION.SDK_INT >= 33) {
                        OutlinedButton(onClick = {
                            notiPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }) { Text("Cấp quyền gửi thông báo tóm tắt") }
                    }

                    FilledTonalButton(onClick = {
                        if (!hasPostNoti && Build.VERSION.SDK_INT >= 33) {
                            notiPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            scope.launch {
                                val sent = DigestNotifier.postDigest(ctx, forceWhenEmpty = true)
                                digestStatus = if (sent) {
                                    "Đã gửi thử thông báo tóm tắt — bạn kéo thanh thông báo xuống xem nhé!"
                                } else {
                                    "Chưa gửi được (kiểm tra quyền thông báo của app)."
                                }
                            }
                        }
                    }) { Text("Gửi thử tóm tắt ngay") }

                    if (digestStatus != null) {
                        Text(
                            digestStatus!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }

        // 2) Chon app can gom (loc rac)
        item {
            Column {
                Text("Chọn app cần gom (chặn rác)", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Mặc định chỉ bật app nhắn tin, email và SMS. Các app quảng cáo/hệ thống bị tắt sẵn — bạn có thể bật thêm ở dưới.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (appItems.isEmpty()) {
            item {
                Text(
                    "Chưa thấy app nào. Khi có thông báo mới, app sẽ tự liệt kê ở đây để bạn bật/tắt.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        } else {
            items(appItems, key = { it.pkg }) { item ->
                val enabled = remember(item.pkg, appToggleVersion) { Prefs.isAppEnabled(ctx, item.pkg) }
                Card {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                item.label,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = if (enabled) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val sub = buildString {
                                append(if (item.isDefault) "Nhắn tin / mail mặc định" else "App khác")
                                if (item.notiCount > 0) append(" · đã thấy ${item.notiCount} thông báo")
                            }
                            Text(
                                sub,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = enabled,
                            onCheckedChange = { on ->
                                Prefs.setAppEnabled(ctx, item.pkg, on)
                                appToggleVersion++
                            },
                        )
                    }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedButton(
                    onClick = {
                        if (dbState == Graph.DbState.Ready) {
                            scope.launch {
                                val count = Graph.repo.purgeDisabledApps(ctx)
                                purgeStatus = if (count > 0) {
                                    "Đã dọn sạch tin cũ từ $count app đang tắt."
                                } else {
                                    "Không có tin cũ nào của app đang tắt cần dọn."
                                }
                            }
                        }
                    },
                ) { Text("Dọn tin cũ của app đang tắt") }
                if (purgeStatus != null) {
                    Text(
                        purgeStatus!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        // 3) Ten cua ban theo app
        item { Text("Tên của bạn theo app", style = MaterialTheme.typography.titleMedium) }
        if (byPkg.isEmpty()) {
            item {
                Text(
                    "Chưa dò được. Nhắn vài tin trong Zalo/Messenger (tin bạn GỬI đi), rồi quay lại đây — app tự liệt kê tên hiển thị của bạn để chọn.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        byPkg.forEach { (pkg, list) ->
            item {
                val chosen = remember(pkg, chosenSelfVersion) { Prefs.selfName(ctx, pkg) }
                Card {
                    Column(Modifier.padding(12.dp)) {
                        Text(Graph.appName(pkg), style = MaterialTheme.typography.titleSmall)
                        if (chosen.isNotBlank()) Text("Đang chọn: $chosen", style = MaterialTheme.typography.bodySmall)
                        list.forEach { s ->
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("${s.name}  (xuất hiện ${s.count} lần)")
                                if (chosen != s.name) {
                                    TextButton(onClick = {
                                        Prefs.setSelfName(ctx, pkg, s.name)
                                        chosenSelfVersion++
                                    }) { Text("Chọn") }
                                } else Text("✓", style = MaterialTheme.typography.titleMedium)
                            }
                        }
                    }
                }
            }
        }

        // 4) Giong tra loi & Tieng Trung & Khung gio
        item { Text("Giọng trả lời cho AI soạn nháp", style = MaterialTheme.typography.titleMedium) }
        item {
            listOf("Mình / bạn (thân mật)", "Anh / chị (xã giao)", "Tiếng Anh").forEachIndexed { i, label ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = replyStyle == i, onClick = {
                        replyStyle = i
                        Prefs.setReplyStyle(ctx, i)
                    })
                    Text(label)
                }
            }
        }
        item {
            Card {
                Row(
                    Modifier.padding(12.dp).fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Tiếng Trung (beta)", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Bật để AI Gemma-3-1B hỗ trợ trả lời tin nhắn tiếng Trung.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Switch(checked = zhBeta, onCheckedChange = { zhBeta = it; Prefs.setZhBeta(ctx, it) })
                }
            }
        }
        item {
            Card {
                Column(Modifier.padding(12.dp)) {
                    Text("Khung giờ (chỉnh giờ chi tiết ở P4)", style = MaterialTheme.typography.titleSmall)
                    Text("Im lặng (DND): ${Prefs.dndStart(ctx)} – ${Prefs.dndEnd(ctx)}")
                    Text("Tóm tắt sáng: ${Prefs.digestTime(ctx)}")
                }
            }
        }
    }
}
