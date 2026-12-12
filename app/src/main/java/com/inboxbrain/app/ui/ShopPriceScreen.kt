package com.inboxbrain.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.inboxbrain.app.collector.NotificationActionCache
import com.inboxbrain.app.core.Folding
import com.inboxbrain.app.core.Graph
import com.inboxbrain.app.core.Prefs
import com.inboxbrain.app.core.NotiDiag
import com.inboxbrain.app.collector.TelegramDismissal
import com.inboxbrain.app.data.db.Conversation
import com.inboxbrain.app.data.db.ShopOffer
import com.inboxbrain.app.data.db.SourcedOffer
import com.inboxbrain.app.domain.ShopPriceParser
import com.inboxbrain.app.domain.ShopRanking
import kotlinx.coroutines.launch

private data class ShopCategoryGroup(
    val productKey: String,
    val displayName: String,
    val icon: String,
    val offers: List<ShopOffer>,
    val bestOffer: ShopOffer?,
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
    val offers by remember { Graph.repo.observeShopOffers() }.collectAsState(initial = emptyList<SourcedOffer>())
    val teleConvs by remember { Graph.repo.observeTelegramConversations() }.collectAsState(initial = emptyList<Conversation>())

    var query by remember { mutableStateOf("") }
    var selectedCategoryKey by remember { mutableStateOf<String?>(null) }
    var actionNote by remember { mutableStateOf<String?>(null) }
    var showTelePicker by remember { mutableStateOf(false) }
    var editingOffer by remember { mutableStateOf<ShopOffer?>(null) }
    var usernameInput by remember { mutableStateOf("") }

    var recentOnly by remember { mutableStateOf(true) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(60_000L)
            now = System.currentTimeMillis()
        }
    }
    val categories = remember(offers, recentOnly, now) {
        val ranked = ShopRanking.groups(offers, if (recentOnly) now - 604_800_000L else 0L)
        val realGroups = ranked.mapValues { (key, sorted) ->
            val first = sorted.first()
            val available = sorted.filter { it.stock_status != "Hết hàng" }
            ShopCategoryGroup(
                productKey = key,
                displayName = "${first.product_name} · ${first.unit_label}",
                icon = ShopPriceParser.iconForCategory(first.product_name),
                offers = sorted,
                bestOffer = available.firstOrNull(),
                shopCount = available.map { ShopRanking.seller(it) }.distinct().size,
            )
        }

        val suggestedPlaceholders = ShopPriceParser.SUGGESTED_CATEGORIES.mapNotNull { (name, icon) ->
            val key = Folding.fold(name).replace(Regex("[^a-z0-9]+"), " ").trim()
            if (ranked.values.any { it.first().product_key == key }) null
            else ShopCategoryGroup(
                productKey = key,
                displayName = name,
                icon = icon,
                offers = emptyList(),
                bestOffer = null,
                shopCount = 0,
            )
        }

        val sortedReal = realGroups.values.sortedWith(
            compareByDescending<ShopCategoryGroup> { it.shopCount }
                .thenBy { it.displayName.lowercase() }
        )
        sortedReal + suggestedPlaceholders
    }

    val realCount = remember(categories) { categories.count { it.offers.isNotEmpty() } }

    // Hop thoai chon thu cong cac bot/kenh Telegram lam Shop bao gia
    if (showTelePicker) {
        var hidden by remember { mutableStateOf(Prefs.hiddenTelegramChats(ctx)) }
        AlertDialog(
            onDismissRequest = { showTelePicker = false },
            title = { Text("Chọn shop từ Telegram") },
            text = {
                if (teleConvs.isEmpty()) {
                    Text(
                        "Chưa thấy cuộc trò chuyện. Dùng Nhập lịch sử Telegram hoặc bật thông báo và xem trước nội dung cho shop.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 320.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        item {
                            Text(
                                "Công tắc để chọn shop. Tích ô bên dưới từng bot để ẩn thông báo riêng sau khi lưu. Trong Telegram, giữ thông báo bật, tắt âm và rung. Các chat trùng tên trong cùng ứng dụng dùng chung lựa chọn.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        items(teleConvs, key = { it.id }) { c ->
                            Column {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(c.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            if (c.thread_key.startsWith("export:")) "Bảng giá đã nhập" else if (c.is_shop) "Đang là Shop báo giá" else "Đang ở Hộp thư",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = BrandColors.Muted,
                                        )
                                    }
                                    Switch(
                                        checked = c.is_shop,
                                        onCheckedChange = { on ->
                                            scope.launch { Graph.repo.setConversationShop(c.id, on) }
                                        },
                                    )
                                }
                                val key = TelegramDismissal.key(c.app_pkg, c.title)
                                if (key != null) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Checkbox(
                                            checked = key in hidden,
                                            onCheckedChange = { checked ->
                                                hidden = if (checked) hidden + key else hidden - key
                                                Prefs.setHiddenTelegramChats(ctx, hidden)
                                            },
                                        )
                                        Text("Ẩn sau khi lưu", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = { showTelePicker = false }) { Text("Xong") }
            },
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
            onRescan = {
                scope.launch {
                    val n = Graph.repo.rescanRecentMessages()
                    actionNote = if (n > 0) "Đã quét lại tin cũ, thêm $n báo giá!" else "Chưa thấy tin báo giá mới nào cho ${activeCategory.displayName}."
                }
            },
            onSeedDemo = {
                scope.launch {
                    Graph.repo.seedDemoData()
                    actionNote = "Đã nạp dữ liệu mẫu (Spotify, Claude API, ChatGPT, Cursor)!"
                }
            },
        )
        return
    }

    val filteredCategories = remember(categories, query) {
        val qFold = Folding.fold(query.trim())
        if (qFold.isBlank()) categories
        else categories.filter { g ->
            Folding.fold(g.displayName).contains(qFold) ||
                g.offers.any { Folding.fold(it.shop_name).contains(qFold) || Folding.fold(it.raw_line).contains(qFold) }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "Shop so sánh giá",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    if (realCount > 0) "$realCount mục có giá · so theo đơn vị"
                    else if (offers.isNotEmpty() && recentOnly) "Chưa có giá trong 7 ngày qua" else "Nhập lịch sử hoặc dán báo giá từ bot",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (realCount > 0) BrandColors.Emerald else BrandColors.Muted,
                )
            }
            FilledTonalButton(
                onClick = { showTelePicker = true },
                shape = RoundedCornerShape(20.dp),
            ) { Text("+ Chọn shop") }
        }

        if (actionNote != null) {
            Text(
                actionNote!!,
                style = MaterialTheme.typography.bodySmall,
                color = BrandColors.Primary,
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }

        if (offers.isNotEmpty() && offers.all { it.source_message.startsWith("demo_") }) {
            Text("Đang xem dữ liệu mẫu", color = BrandColors.Muted, style = MaterialTheme.typography.labelMedium)
        }
        TelegramLiveStatus(offers)
        TelegramImport()
        if (offers.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(recentOnly, { recentOnly = true }, { Text("7 ngày qua") })
                FilterChip(!recentOnly, { recentOnly = false }, { Text("Cả lịch sử") })
            }
        }

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = Color.White,
                unfocusedContainerColor = Color.White,
                unfocusedBorderColor = BrandColors.Border,
            ),
            singleLine = true,
            placeholder = { Text("Tìm sản phẩm (Spotify, Claude API...)") },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    TextButton(onClick = { query = "" }) { Text("✕") }
                }
            },
        )

        Spacer(Modifier.height(10.dp))

        if (filteredCategories.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(
                    "Chưa có mục \"$query\". Khi bot Telegram nhắn tin có tên sản phẩm này kèm giá, mục đó sẽ tự xuất hiện tại đây.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = BrandColors.Muted,
                )
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 12.dp),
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
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = Color.White,
        border = BorderStroke(
            width = if (best != null) 1.2.dp else 1.dp,
            color = if (best != null) Color(0xFFA7F3D0) else BrandColors.Border,
        ),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "${group.icon} ${group.displayName}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                if (best != null) {
                    val unitPriceText = best.unit_price_display.ifBlank { best.price_display }
                    Text(
                        "Rẻ nhất: $unitPriceText",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = BrandColors.Emerald,
                    )
                    Text(
                        "${group.shopCount} shop báo giá · thấp nhất tại ${best.shop_name}",
                        style = MaterialTheme.typography.bodySmall,
                        color = BrandColors.Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    Text(
                        if (group.offers.isEmpty()) "Chưa có báo giá" else "Tất cả đã hết hàng",
                        style = MaterialTheme.typography.bodySmall,
                        color = BrandColors.Muted,
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Text(
                "→",
                fontSize = 20.sp,
                color = if (best != null) BrandColors.Emerald else BrandColors.Muted,
            )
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
    onRescan: () -> Unit,
    onSeedDemo: () -> Unit,
) {
    fun term(o: ShopOffer) = when (val duration = o.plan_duration.substringBefore(" · ")) {
        "30 ngày", "1 tháng" -> "1 tháng / 30 ngày"
        "" -> "Chưa rõ kỳ hạn"
        else -> duration
    }
    val terms = category.offers.map { term(it) }.distinct().sortedBy { it != "1 tháng / 30 ngày" }
    var selectedTerm by remember(category.productKey) { mutableStateOf<String?>(null) }
    LaunchedEffect(terms) {
        if (selectedTerm != null && terms.none { it == selectedTerm }) selectedTerm = null
    }
    val visible = category.offers.filter { selectedTerm == null || term(it) == selectedTerm }
    val sellers = visible.filter { it.stock_status != "Hết hàng" }.map { ShopRanking.seller(it) }.distinct().size
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onBack) { Text("← Danh mục") }
            Spacer(Modifier.width(4.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "${category.icon} ${category.displayName}",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (sellers > 0) "$sellers shop · giá theo tin gần nhất của từng gói"
                    else if (category.offers.isEmpty()) "Chưa có tin báo giá mới" else "Tất cả đã hết hàng",
                    style = MaterialTheme.typography.labelSmall,
                    color = BrandColors.Muted,
                )
            }
        }

        if (actionNote != null) {
            Text(
                actionNote,
                style = MaterialTheme.typography.bodySmall,
                color = BrandColors.Primary,
                modifier = Modifier.padding(vertical = 4.dp),
            )
        }

        if (terms.size > 1) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item { FilterChip(selectedTerm == null, { selectedTerm = null }, { Text("Tất cả") }) }
                items(terms) { term ->
                    FilterChip(selectedTerm == term, { selectedTerm = term }, { Text(term) })
                }
            }
        }
        if (visible.any { it.price_display.startsWith("$") }) {
            Text("Quy đổi ước tính 1 USD/USDT ≈ 25.500đ", style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(6.dp))

        if (category.offers.isEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = Color.White,
                border = BorderStroke(1.dp, BrandColors.Border),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Chưa có shop nào báo giá ${category.displayName}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "Quay lại danh mục để nhập result.json hoặc dán giá. Với tin mới, bật thông báo và xem trước nội dung cho shop trong Telegram.",
                        style = MaterialTheme.typography.bodySmall,
                        color = BrandColors.Muted,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onRescan) { Text("Quét lại tin") }
                        OutlinedButton(onClick = onSeedDemo) { Text("Xem thử mẫu") }
                    }
                }
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 12.dp),
            ) {
                itemsIndexed(visible, key = { _, o -> o.id }) { idx, offer ->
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
    val unitPriceText = offer.unit_price_display.ifBlank { offer.price_display }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = if (isCheapest) BrandColors.EmeraldSoft else Color.White,
        border = BorderStroke(
            width = if (isCheapest) 1.5.dp else 1.dp,
            color = if (isCheapest) BrandColors.Emerald else BrandColors.Border,
        ),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (isCheapest) BrandColors.Emerald else Color(0xFFE5E7EB),
                ) {
                    Text(
                        if (isCheapest) "🏆 #1 RẺ NHẤT / ĐƠN VỊ" else "#$rank",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (isCheapest) Color.White else BrandColors.Ink,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(TimeFormat.fullTime(offer.ts) + if (System.currentTimeMillis() - offer.ts > 604800000L) " · cũ hơn 7 ngày" else "", style = MaterialTheme.typography.labelSmall, color = BrandColors.Muted)
                    if (offer.shop_username.isBlank()) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Gắn @bot",
                            style = MaterialTheme.typography.labelSmall,
                            color = BrandColors.Primary,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable(onClick = onSetUsername),
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Tin gốc",
                        style = MaterialTheme.typography.labelSmall,
                        color = BrandColors.Primary,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable(onClick = onViewThread),
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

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
                        color = BrandColors.Primary,
                        textDecoration = TextDecoration.Underline,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val meta = buildString {
                        if (offer.shop_username.isNotBlank()) append("@${offer.shop_username} · ")
                        append("Bấm tên shop để mở Telegram")
                    }
                    Text(meta, style = MaterialTheme.typography.labelSmall, color = BrandColors.Muted)
                }

                Spacer(Modifier.width(10.dp))

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        unitPriceText,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (isCheapest) BrandColors.Emerald else BrandColors.Ink,
                    )
                    val packInfo = buildString {
                        if (offer.plan_duration.isNotBlank()) append("${offer.plan_duration}: ")
                        append(offer.price_display)
                    }
                    Text(packInfo, style = MaterialTheme.typography.bodySmall, color = BrandColors.Muted)
                }
            }

            if (offer.stock_status.isNotBlank() || offer.raw_line.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                val detail = buildString {
                    if (offer.stock_status.isNotBlank()) append("[${offer.stock_status}] ")
                    append(offer.raw_line)
                }
                Text(
                    detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = BrandColors.Muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun TelegramLiveStatus(rows: List<SourcedOffer>) {
    val diag by NotiDiag.state.collectAsState()
    val ctx = LocalContext.current
    val enabled = Prefs.isAppEnabled(ctx, "org.telegram.messenger")
    val latest = remember(rows) {
        rows.asSequence().filter {
            !it.source_key.startsWith("export:") && !it.source_message.startsWith("demo_") &&
                ShopPriceParser.isTelegram(it.offer.pkg)
        }.map { it.offer }.sortedByDescending { it.ts }.take(24).toList()
    }
    var expanded by remember { mutableStateOf(false) }
    val label = when {
        !enabled -> "Telegram đang tắt trong bộ lọc ứng dụng"
        !diag.listenerConnected -> "Đang chờ kết nối quyền đọc thông báo"
        latest.isEmpty() -> "Đang nghe Telegram · Chưa nhận giá qua thông báo"
        else -> "Giá mới nhất qua Telegram · " + TimeFormat.fullTime(latest.first().ts)
    }
    Column(Modifier.fillMaxWidth().clickable { expanded = true }.padding(bottom = 8.dp)) {
        Text(label, color = if (enabled && diag.listenerConnected) BrandColors.Emerald else BrandColors.Muted,
            style = MaterialTheme.typography.labelMedium)
        latest.firstOrNull()?.let {
            Text("${it.shop_name} · ${it.product_name} · ${it.price_display}  ›",
                style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    if (expanded) AlertDialog(
        onDismissRequest = { expanded = false },
        title = { Text("Giá từ thông báo Telegram") },
        text = {
            LazyColumn(Modifier.heightIn(max = 410.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Text("Chỉ hiện giá đọc được qua thông báo. Tin bị tắt, thiếu nội dung hoặc chỉ có ảnh có thể bị bỏ sót. Để bổ sung, nhập lại lịch sử Telegram.",
                        style = MaterialTheme.typography.bodySmall)
                }
                items(latest, key = { it.id }) { o ->
                    Column {
                        Text(o.shop_name + " · " + TimeFormat.fullTime(o.ts), fontWeight = FontWeight.SemiBold)
                        Text(listOf(o.product_name, o.plan_duration, o.price_display, o.stock_status)
                            .filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { expanded = false }) { Text("Đóng") } }
    )
}
