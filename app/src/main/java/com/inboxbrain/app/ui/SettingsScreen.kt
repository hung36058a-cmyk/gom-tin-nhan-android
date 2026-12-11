package com.inboxbrain.app.ui

import android.Manifest
import android.content.Intent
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
import com.inboxbrain.app.core.AppFilter
import com.inboxbrain.app.core.Graph
import com.inboxbrain.app.core.Prefs
import com.inboxbrain.app.data.db.SeenApp
import com.inboxbrain.app.data.db.SelfName
import com.inboxbrain.app.work.DigestNotifier
import com.inboxbrain.app.work.DigestScheduler
import kotlinx.coroutines.launch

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

    // Hoist trang thai Prefs de UI phan hoi tuc thi khi bam Switch / Chon
    var replyStyle by remember { mutableIntStateOf(Prefs.replyStyle(ctx)) }
    var zhBeta by remember { mutableStateOf(Prefs.zhBeta(ctx)) }
    var digestOn by remember { mutableStateOf(Prefs.digestEnabled(ctx)) }
    var hasPostNoti by remember { mutableStateOf(DigestNotifier.hasPostPermission(ctx)) }
    var digestStatus by remember { mutableStateOf<String?>(null) }
    var purgeStatus by remember { mutableStateOf<String?>(null) }
    var chosenSelfVersion by remember { mutableIntStateOf(0) }
    var appToggleVersion by remember { mutableIntStateOf(0) }

    val notiPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { ok ->
        hasPostNoti = ok || DigestNotifier.hasPostPermission(ctx)
        digestStatus = if (hasPostNoti) "Đã cấp quyền gửi thông báo tóm tắt!" else "Bạn chưa cấp quyền thông báo."
    }

    // Gop app mac dinh da cai tren may + cac app tung ban thong bao (seenApps)
    val appItems = remember(seenApps) {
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

    val byPkg = remember(candidates) { candidates.groupBy { it.pkg } }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 16.dp),
    ) {
        if (!granted) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                    Column(Modifier.padding(12.dp)) {
                        Text("Chưa có quyền đọc thông báo", style = MaterialTheme.typography.titleSmall)
                        Text("Không có quyền này app không gom được tin.", style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(6.dp))
                        Row {
                            Button(onClick = {
                                ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                            }) { Text("Mở cài đặt") }
                            Spacer(Modifier.width(8.dp))
                            TextButton(onClick = onCheck) { Text("Kiểm tra lại") }
                        }
                    }
                }
            }
        }

        // 1) Tom tat sang 7:30
        item {
            Card {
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

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                    }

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
                // doc appToggleVersion de force recompose khi user bam Switch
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

        // 3) Ten cua ban theo app (tu P1)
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

        // 4) Giong tra loi & Tieng Trung & Khung gio (tu P1)
        item { Text("Giọng trả lời (dùng cho AI soạn nháp ở P3)", style = MaterialTheme.typography.titleMedium) }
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
                            "Tắt trước. Bật khi bạn cần AI xử lý tin tiếng Trung (P3).",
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
