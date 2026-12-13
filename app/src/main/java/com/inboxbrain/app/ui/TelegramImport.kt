package com.inboxbrain.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.inboxbrain.app.core.Graph
import com.inboxbrain.app.domain.HistoryScan
import com.inboxbrain.app.domain.HistoryShop
import com.inboxbrain.app.domain.TelegramHistory
import com.inboxbrain.app.domain.WebPrices
import com.inboxbrain.app.domain.ShopLinks
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun TelegramImport(savedPages: List<String>) {
    var web by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var report by remember { mutableStateOf<HistoryScan?>(null) }
    var note by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var manual by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            note = "Đang đọc báo giá…"
            try {
                val scanned = withContext(Dispatchers.IO) {
                    var chats = 0
                    var messages = 0
                    val shops = mutableListOf<HistoryShop>()
                    for (uri in uris.distinct()) {
                        val input = requireNotNull(ctx.contentResolver.openInputStream(uri))
                        val scan = input.bufferedReader().use { source ->
                            TelegramHistory.scan(source) { n ->
                                ensureActive()
                                note = "Đang quét ${messages + n} tin…"
                            }
                        }
                        shops.addAll(scan.shops)
                        chats += scan.chats
                        messages += scan.messages
                    }
                    HistoryScan(chats, messages, shops)
                }
                note = "Đã quét ${scanned.messages} tin · ${scanned.chats} cuộc trò chuyện"
                if (scanned.shops.isEmpty()) {
                    note += ". Chưa thấy giá SaaS. Nếu bot chỉ hiện giá trên nút hoặc ảnh, hãy dán bảng giá."
                } else report = scanned
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                note = "Không đọc được tệp. Chọn result.json do Telegram Desktop xuất ở định dạng JSON. Chưa lưu dữ liệu."
            } finally {
                busy = false
            }
        }
    }

    fun save(shops: List<HistoryShop>) {
        scope.launch {
            busy = true
            try {
                val count = withContext(Dispatchers.IO) { Graph.repo.saveHistory(shops) }
                report = null
                manual = false
                note = if (count > 0) "Đã lưu $count báo giá mới từ ${shops.size} nguồn."
                    else "Các báo giá này đã có trong Shop."
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                note = "Chưa lưu được báo giá. Hãy kiểm tra dung lượng trống."
                report = null
                manual = false
            } finally {
                busy = false
            }
        }
    }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Button(
            onClick = { picker.launch(arrayOf("*/*")) },
            enabled = !busy,
            modifier = Modifier.weight(1f),
        ) { Text("Nhập JSON") }
        TextButton(onClick = { web = true }, enabled = !busy) { Text("Trang web") }
        TextButton(onClick = { manual = true }, enabled = !busy) { Text("Dán giá") }
    }
    Text(
        note.ifBlank { "Nhập JSON Telegram hoặc bảng giá Zalo đã chuẩn hóa. Chọn nguồn để lưu trên máy." },
        style = MaterialTheme.typography.bodySmall, color = BrandColors.Muted,
        modifier = Modifier.padding(bottom = 8.dp),
    )
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    report?.let { scan ->
        var selected by remember(scan) { mutableStateOf(emptySet<Int>()) }
        AlertDialog(
            onDismissRequest = { if (!busy) report = null },
            title = { Text("Chọn nguồn giá (${selected.size}/${scan.shops.size})") },
            text = {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    item {
                        Text(if (scan.shops.firstOrNull()?.pkg == ShopLinks.WEB) "Chọn từng giá sau khi kiểm tra đường dẫn." else "${scan.messages} tin · ${scan.chats} cuộc trò chuyện. Kiểm tra tên và giá trước khi lưu. Các tin khác được bỏ qua.")
                        TextButton(onClick = {
                            selected = if (selected.size == scan.shops.size) emptySet() else scan.shops.indices.toSet()
                        }) { Text(if (selected.size == scan.shops.size) "Bỏ chọn hết" else "Chọn tất cả") }
                    }
                    itemsIndexed(scan.shops) { i, shop ->
                        Row(Modifier.fillMaxWidth().clickable {
                            selected = if (i in selected) selected - i else selected + i
                        }.padding(vertical = 8.dp)) {
                            Checkbox(i in selected, onCheckedChange = null)
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text("${ShopLinks.source(shop.pkg)} · ${shop.title} · ${shop.quotes.size} giá", style = MaterialTheme.typography.titleSmall)
                                shop.destination.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                                val q = shop.quotes.maxBy { it.time }
                                q.offer.saleUrl?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                                Text("${q.offer.productName} · ${q.offer.planDuration} · ${q.offer.priceDisplay} · ${TimeFormat.fullTime(q.time)}",
                                    style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = { save(selected.map { scan.shops[it] }) },
                    enabled = !busy && selected.isNotEmpty()) { Text("Lưu vào Shop") }
            },
            dismissButton = { TextButton(onClick = { report = null }, enabled = !busy) { Text("Hủy") } },
        )
    }
    if (web) {
        var address by remember { mutableStateOf("") }
        var error by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { if (!busy) web = false },
            title = { Text("Đọc giá trang bán") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("Chỉ tải trang HTTPS công khai bạn chọn. Không gửi tin nhắn. Trang đã lưu sẽ được đọc lại khi bật Đồng bộ nền, kể cả qua 4G.")
                    OutlinedTextField(address, { address = it }, label = { Text("https://…") }, enabled = !busy)
                    if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
                    if (busy) LinearProgressIndicator()
                    savedPages.filter { ShopLinks.https(it) != null }.forEach { url ->
                        TextButton(onClick = { address = url }, enabled = !busy) { Text(url, maxLines = 2) }
                    }
                }
            },
            confirmButton = {
                Button(enabled = !busy && ShopLinks.https(address) != null, onClick = {
                    busy = true
                    scope.launch {
                        try {
                            val page = withContext(Dispatchers.IO) { WebPrices.read(address) }
                            if (page == null) error = "Chưa tách được giá. Thử trang từng gói hoặc Dán giá."
                            else {
                                report = HistoryScan(1, page.quotes.size, page.quotes.map { page.copy(quotes = listOf(it)) })
                                web = false
                            }
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { error = "Không đọc được trang. Kiểm tra mạng và dùng link cuối sau chuyển hướng." }
                        finally { busy = false }
                    }
                }) { Text("Đọc giá") }
            },
            dismissButton = { TextButton(onClick = { web = false }, enabled = !busy) { Text("Hủy") } }
        )
    }
    if (manual) {
        var link by remember { mutableStateOf("") }
        var title by remember { mutableStateOf("") }
        var body by remember { mutableStateOf("") }
        val shop = remember(title, body, link) { TelegramHistory.pasted(title, body, System.currentTimeMillis(), link) }
        AlertDialog(
            onDismissRequest = { if (!busy) manual = false },
            title = { Text("Dán bảng giá") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(title, { title = it }, label = { Text("Tên shop hoặc @bot") }, singleLine = true)
                    OutlinedTextField(link, { link = it }, label = { Text("Link shop, zalo.me/… hoặc @bot") }, singleLine = true)
                    OutlinedTextField(body, { body = it }, label = { Text("Mỗi gói một dòng") },
                        placeholder = { Text("Claude Pro 1 tháng 150k") }, minLines = 3, maxLines = 6)
                    shop?.quotes?.take(20)?.forEach { Text("${it.offer.productName} · ${it.offer.planDuration} · ${it.offer.priceDisplay}") }
                    Text(shop?.let { "Nhận ra ${it.quotes.size} giá · ghi theo giờ dán." }
                        ?: "Nhập tên và giá kèm đơn vị như 150k hoặc 6 USD.")
                }
            },
            confirmButton = { Button(enabled = !busy && shop != null, onClick = {
                shop?.let { save(listOf(it)) }
            }) { Text("Lưu") } },
            dismissButton = { TextButton(onClick = { manual = false }, enabled = !busy) { Text("Hủy") } },
        )
    }
}
