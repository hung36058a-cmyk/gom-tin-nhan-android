package com.inboxbrain.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.inboxbrain.app.collector.NotificationActionCache
import com.inboxbrain.app.core.Folding
import com.inboxbrain.app.core.Graph
import com.inboxbrain.app.data.db.ShopOffer
import kotlinx.coroutines.launch

@Composable
fun ShopPriceScreen(onOpenConv: (Long) -> Unit) {
    DbGate {
        ShopPriceReady(onOpenConv = onOpenConv)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShopPriceReady(onOpenConv: (Long) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val offers by Graph.repo.observeShopOffers().collectAsState(initial = emptyList<ShopOffer>())

    var query by remember { mutableStateOf("") }
    var selectedProduct by remember { mutableStateOf<String?>(null) }
    var actionNote by remember { mutableStateOf<String?>(null) }
    var editingOffer by remember { mutableStateOf<ShopOffer?>(null) }
    var usernameInput by remember { mutableStateOf("") }

    // Danh sach nhom san pham pho bien de bam loc 1 cham (vd: ChatGPT Plus, Claude Pro, Cursor Pro)
    val productKeys = remember(offers) {
        offers.groupBy { it.product_key }
            .entries
            .sortedByDescending { it.value.size }
            .take(12)
            .map { (key, list) -> key to list.first().product_name.substringBefore(" (") }
    }

    // Gia re nhat cho moi product_key (bo qua muc het hang neu co muc khac con hang)
    val cheapestIdByProduct = remember(offers) {
        offers.groupBy { it.product_key }.mapValues { (_, list) ->
            val avail = list.filter { it.stock_status != "Hết hàng" }.ifEmpty { list }
            avail.minByOrNull { it.price_vnd }?.id
        }
    }

    val filtered = remember(offers, query, selectedProduct) {
        val qFold = Folding.fold(query.trim())
        offers.filter { o ->
            val matchChip = selectedProduct == null || o.product_key == selectedProduct
            val matchQuery = qFold.isBlank() ||
                Folding.fold(o.product_name).contains(qFold) ||
                Folding.fold(o.shop_name).contains(qFold) ||
                Folding.fold(o.raw_line).contains(qFold)
            matchChip && matchQuery
        }.sortedWith(compareBy<ShopOffer> { it.stock_status == "Hết hàng" }.thenBy { it.price_vnd }.thenByDescending { it.ts })
    }

    if (editingOffer != null) {
        val target = editingOffer!!
        AlertDialog(
            onDismissRequest = { editingOffer = null },
            title = { Text("Gắn @username shop Telegram") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Nhập @username của \"${target.shop_name}\" (ví dụ: @ten_shop_bot) để lần sau bấm \"Mở shop →\" nhảy thẳng vào đúng bot đó.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = usernameInput,
                        onValueChange = { usernameInput = it },
                        singleLine = true,
                        label = { Text("@username") },
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val u = usernameInput.trim()
                    scope.launch { Graph.repo.updateShopUsername(target.conv_id, u) }
                    editingOffer = null
                }) { Text("Lưu") }
            },
            dismissButton = {
                TextButton(onClick = { editingOffer = null }) { Text("Hủy") }
            },
        )
    }

    Column(Modifier.fillMaxSize()) {
        Text(
            "So sánh giá shop Telegram (${offers.size})",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            "Tự gom báo giá acc/API/SaaS từ các bot Telegram, xếp từ rẻ nhất đến đắt nhất — bấm \"Mở shop →\" để sang Telegram mua.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(6.dp))

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("Tìm gói / sản phẩm (vd: ChatGPT, Claude, Cursor...)") },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    TextButton(onClick = { query = "" }) { Text("✕") }
                }
            },
        )

        if (productKeys.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    FilterChip(
                        selected = selectedProduct == null,
                        onClick = { selectedProduct = null },
                        label = { Text("Tất cả") },
                    )
                }
                items(productKeys) { (key, label) ->
                    FilterChip(
                        selected = selectedProduct == key,
                        onClick = { selectedProduct = if (selectedProduct == key) null else key },
                        label = { Text(label) },
                    )
                }
            }
        }

        if (actionNote != null) {
            Text(
                actionNote!!,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(vertical = 4.dp),
            )
        }

        Spacer(Modifier.height(6.dp))

        if (filtered.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(
                    "Chưa có báo giá nào. Khi bot/shop Telegram nhắn tin báo giá (hoặc bạn mở Cài đặt → \"Tạo dữ liệu mẫu\" để thử ngay), bảng so sánh rẻ nhất sẽ hiện ở đây.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(filtered, key = { it.id }) { offer ->
                    val isCheapest = cheapestIdByProduct[offer.product_key] == offer.id
                    OfferCard(
                        offer = offer,
                        isCheapest = isCheapest,
                        onOpenShop = {
                            scope.launch {
                                val conv = Graph.repo.getConversation(offer.conv_id)
                                val tk = conv?.thread_key.orEmpty()
                                val user = offer.shop_username.ifBlank { conv?.shop_username.orEmpty() }
                                actionNote = NotificationActionCache.openConversation(
                                    ctx = ctx,
                                    pkg = offer.pkg,
                                    threadKey = tk,
                                    shopUsername = user,
                                    fallbackCopyText = offer.shop_name,
                                )
                            }
                        },
                        onSetUsername = {
                            usernameInput = offer.shop_username
                            editingOffer = offer
                        },
                        onViewThread = { onOpenConv(offer.conv_id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun OfferCard(
    offer: ShopOffer,
    isCheapest: Boolean,
    onOpenShop: () -> Unit,
    onSetUsername: () -> Unit,
    onViewThread: () -> Unit,
) {
    val containerColor = if (isCheapest) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = containerColor),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    offer.product_name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    offer.price_display,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            Spacer(Modifier.height(4.dp))

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val shopLabel = buildString {
                    if (isCheapest) append("🏆 RẺ NHẤT · ")
                    append(offer.shop_name)
                    if (offer.shop_username.isNotBlank()) append(" (@${offer.shop_username})")
                    if (offer.stock_status.isNotBlank()) append(" · ${offer.stock_status}")
                }
                Text(
                    shopLabel,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    TimeFormat.fullTime(offer.ts),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (offer.raw_line.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    offer.raw_line,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(Modifier.height(8.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(onClick = onOpenShop) { Text("Mở shop →") }
                if (offer.shop_username.isBlank()) {
                    OutlinedButton(onClick = onSetUsername) { Text("Gắn @bot") }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onViewThread) { Text("Tin gốc") }
            }
        }
    }
}
