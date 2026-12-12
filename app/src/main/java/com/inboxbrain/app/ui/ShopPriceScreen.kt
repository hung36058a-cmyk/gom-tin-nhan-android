package com.inboxbrain.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.inboxbrain.app.collector.NotificationActionCache
import com.inboxbrain.app.core.Folding
import com.inboxbrain.app.core.Graph
import com.inboxbrain.app.data.db.ShopOffer
import kotlinx.coroutines.launch

private data class ShopCategoryGroup(
    val productKey: String,
    val displayName: String,
    val offers: List<ShopOffer>,
    val bestOffer: ShopOffer,
    val shopCount: Int,
)

@Composable
fun ShopPriceScreen(onOpenConv: (Long) -> Unit) {
    DbGate {
        ShopPriceReady(onOpenConv = onOpenConv)
    }
}

@Composable
private fun ShopPriceReady(onOpenConv: (Long) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val offers by Graph.repo.observeShopOffers().collectAsState(initial = emptyList<ShopOffer>())

    var query by remember { mutableStateOf("") }
    var selectedCategoryKey by remember { mutableStateOf<String?>(null) }
    var actionNote by remember { mutableStateOf<String?>(null) }
    var editingOffer by remember { mutableStateOf<ShopOffer?>(null) }
    var usernameInput by remember { mutableStateOf("") }

    // Gom theo tung muc san pham (Spotify, Claude API, ChatGPT Plus...),
    // moi shop + cung goi chi giu bao gia MOI NHAT (tranh trung gia cu) va xep theo DON GIA RE NHAT.
    val categories = remember(offers) {
        offers.groupBy { it.product_key }.map { (key, list) ->
            val latestPerShopPlan = list
                .sortedByDescending { it.ts }
                .distinctBy { "${it.conv_id}|${it.plan_duration.lowercase()}" }
            val sorted = latestPerShopPlan.sortedWith(
                compareBy<ShopOffer> { it.stock_status == "Hết hàng" }
                    .thenBy { if (it.unit_price_vnd > 0L) it.unit_price_vnd else it.price_vnd }
                    .thenBy { it.price_vnd }
                    .thenByDescending { it.ts }
            )
            ShopCategoryGroup(
                productKey = key,
                displayName = sorted.first().product_name,
                offers = sorted,
                bestOffer = sorted.first(),
                shopCount = sorted.map { it.conv_id }.distinct().size,
            )
        }.sortedWith(
            compareByDescending<ShopCategoryGroup> { it.shopCount }
                .thenBy { it.displayName.lowercase() }
        )
    }

    if (editingOffer != null) {
        val target = editingOffer!!
        AlertDialog(
            onDismissRequest = { editingOffer = null },
            title = { Text("Gắn @username shop Telegram") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Nhập @username của \"${target.shop_name}\" (ví dụ: @ten_shop_bot) để bấm vào tên shop là nhảy thẳng sang Telegram.",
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

    // CAP 2: Khi da bam vao 1 muc san pham (vd: Spotify, Claude API...) -> hien danh sach cac ben ban
    val activeCategory = remember(categories, selectedCategoryKey) {
        selectedCategoryKey?.let { key -> categories.firstOrNull { it.productKey == key } }
    }
    if (activeCategory != null) {
        BackHandler {
            selectedCategoryKey = null
            actionNote = null
        }
        ShopCategoryDetail(
            category = activeCategory,
            actionNote = actionNote,
            onBack = {
                selectedCategoryKey = null
                actionNote = null
            },
            onTapShopName = { offer ->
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
            onSetUsername = { offer ->
                usernameInput = offer.shop_username
                editingOffer = offer
            },
            onViewThread = onOpenConv,
        )
        return
    }

    // CAP 1: Danh muc san pham (Shop) — bam vao thu muon mua de xem danh sach cac shop ban
    val filteredCategories = remember(categories, query) {
        val qFold = Folding.fold(query.trim())
        if (qFold.isBlank()) categories
        else categories.filter { g ->
            Folding.fold(g.displayName).contains(qFold) ||
                g.offers.any { Folding.fold(it.shop_name).contains(qFold) || Folding.fold(it.raw_line).contains(qFold) }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Text(
            "Shop so sánh giá (${categories.size} mục)",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            "Bấm vào món muốn mua (Spotify, Claude API, ChatGPT...) để xem danh sách các shop xếp từ giá rẻ nhất / đơn vị.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(8.dp))

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("Tìm sản phẩm (Spotify, Claude API...)") },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    TextButton(onClick = { query = "" }) { Text("✕") }
                }
            },
        )

        Spacer(Modifier.height(8.dp))

        if (filteredCategories.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(
                    "Chưa có sản phẩm nào trong Shop.\nKhi các bot Telegram nhắn tin báo giá (hoặc bạn vào Cài đặt → \"Tạo dữ liệu mẫu\" để xem thử Spotify / Claude API / ChatGPT), các mục sản phẩm sẽ tự hiện ở đây.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(filteredCategories, key = { it.productKey }) { group ->
                    CategoryCard(
                        group = group,
                        onClick = { selectedCategoryKey = group.productKey },
                    )
                }
            }
        }
    }
}

@Composable
private fun CategoryCard(
    group: ShopCategoryGroup,
    onClick: () -> Unit,
) {
    val best = group.bestOffer
    val unitPriceText = best.unit_price_display.ifBlank { best.price_display }
    ElevatedCard(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    group.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    "Rẻ nhất: $unitPriceText",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    "${group.shopCount} shop đang bán (${group.offers.size} mức giá) · rẻ nhất tại ${best.shop_name}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            Text("→", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun ShopCategoryDetail(
    category: ShopCategoryGroup,
    actionNote: String?,
    onBack: () -> Unit,
    onTapShopName: (ShopOffer) -> Unit,
    onSetUsername: (ShopOffer) -> Unit,
    onViewThread: (Long) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onBack) { Text("← Danh mục") }
            Spacer(Modifier.width(4.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    category.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${category.shopCount} shop · xếp từ rẻ nhất / đơn vị · bấm tên shop để sang Telegram",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (actionNote != null) {
            Text(
                actionNote,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(vertical = 4.dp),
            )
        }

        Spacer(Modifier.height(6.dp))

        LazyColumn(
            Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(category.offers, key = { _, o -> o.id }) { idx, offer ->
                val isCheapest = idx == 0 && offer.stock_status != "Hết hàng"
                SellerRankCard(
                    rank = idx + 1,
                    offer = offer,
                    isCheapest = isCheapest,
                    onTapShopName = { onTapShopName(offer) },
                    onSetUsername = { onSetUsername(offer) },
                    onViewThread = { onViewThread(offer.conv_id) },
                )
            }
        }
    }
}

@Composable
private fun SellerRankCard(
    rank: Int,
    offer: ShopOffer,
    isCheapest: Boolean,
    onTapShopName: () -> Unit,
    onSetUsername: () -> Unit,
    onViewThread: () -> Unit,
) {
    val container = if (isCheapest) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    val unitPriceText = offer.unit_price_display.ifBlank { offer.price_display }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = container),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (isCheapest) "#1 🏆 RẺ NHẤT / ĐƠN VỊ" else "#$rank",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        TimeFormat.fullTime(offer.ts),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (offer.shop_username.isBlank()) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Gắn @bot",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.clickable(onClick = onSetUsername),
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Tin gốc",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable(onClick = onViewThread),
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            // TEN SHOP BAM DUOC DE CHUYEN HUONG THANG QUA TELEGRAM
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    Modifier
                        .weight(1f)
                        .clickable(onClick = onTapShopName)
                        .padding(vertical = 2.dp)
                ) {
                    Text(
                        "🏪 ${offer.shop_name}  →",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        textDecoration = TextDecoration.Underline,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val meta = buildString {
                        if (offer.shop_username.isNotBlank()) append("@${offer.shop_username} · ")
                        append("Bấm tên shop để mở Telegram")
                    }
                    Text(
                        meta,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Spacer(Modifier.width(10.dp))

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        unitPriceText,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    val packInfo = buildString {
                        if (offer.plan_duration.isNotBlank()) append("${offer.plan_duration}: ")
                        append(offer.price_display)
                    }
                    Text(
                        packInfo,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }

            if (offer.stock_status.isNotBlank() || offer.raw_line.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                val detail = buildString {
                    if (offer.stock_status.isNotBlank()) append("[${offer.stock_status}] ")
                    append(offer.raw_line)
                }
                Text(
                    detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
