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
import com.inboxbrain.app.domain.OfficialPrices
import com.inboxbrain.app.work.PriceBook
import com.inboxbrain.app.domain.ShopLinks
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

    var feed by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var selectedCategoryKey by remember { mutableStateOf<String?>(null) }
    var actionNote by remember { mutableStateOf<String?>(null) }
    var showTelePicker by remember { mutableStateOf(false) }
    var editingOffer by remember { mutableStateOf<ShopOffer?>(null) }
    var usernameInput by remember { mutableStateOf("") }

    var monthlyOnly by remember { mutableStateOf(false) }
    var recentOnly by remember { mutableStateOf(true) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(60_000L)
            now = System.currentTimeMillis()
        }
    }
    val categories = remember(offers, recentOnly, now, monthlyOnly) {
        val ranked = ShopRanking.groups(offers, if (recentOnly) now - 604_800_000L else 0L)
        val realGroups = ranked.mapValues { (_, rows) ->
            if (monthlyOnly) rows.filter { ShopRanking.term(it) == ShopRanking.MONTH } else rows
        }.filterValues { it.isNotEmpty() }.mapValues { (key, sorted) ->
            val first = sorted.first()
            val available = sorted.filter { it.price_vnd > 0L && it.stock_status != "Hết hàng" }
            ShopCategoryGroup(
                productKey = key,
                displayName = first.product_name + " · " + first.product_key.substringAfter("|", first.unit_label),
                icon = ShopPriceParser.iconForCategory(first.product_name),
                offers = sorted,
                bestOffer = available.firstOrNull(),
                shopCount = available.map { ShopRanking.seller(it) }.distinct().size,
            )
        }

        realGroups.values.sortedWith(
            compareByDescending<ShopCategoryGroup> { it.bestOffer?.let(ShopRanking::term) == ShopRanking.MONTH }
                .thenByDescending { it.shopCount }
                .thenBy { it.displayName.lowercase() }
        )
    }

    val realCount = remember(categories) { categories.count { it.offers.isNotEmpty() } }

    // Hop thoai chon thu cong cac bot/kenh Telegram lam Shop bao gia
    if (showTelePicker) {
        var hidden by remember { mutableStateOf(Prefs.hiddenTelegramChats(ctx)) }
        AlertDialog(
            onDismissRequest = { showTelePicker = false },
            title = { Text("Nguồn Zalo và Telegram") },
            text = {
                if (teleConvs.isEmpty()) {
                    Text(
                        "Chưa thấy tin bán mới. Bật xem trước thông báo và chờ lượt quét 100 phút.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 320.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        item {
                            Text(
                                "Tắt để ngừng gom và ẩn tin cũ. Bật lại để hiện. Các nguồn trùng tên trong cùng ứng dụng dùng chung lựa chọn.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        items(teleConvs.distinctBy { ShopLinks.source(it.app_pkg) to it.title_search }, key = { it.id }) { c ->
                            Column {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text("${ShopLinks.source(c.app_pkg)} · ${c.title}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            if (c.is_shop) "Đang gom tin bán hàng" else "Đã loại trừ",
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
        val username = ShopLinks.normalize(usernameInput, target.pkg)
        AlertDialog(
            onDismissRequest = { editingOffer = null },
            title = { Text("Gắn link bán hàng") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Dán link của ${target.shop_name}. Link riêng trên từng báo giá được ưu tiên.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = usernameInput,
                        onValueChange = { usernameInput = it },
                        singleLine = true,
                        label = { Text("https://… · zalo.me/… · @bot") },
                        isError = usernameInput.isNotBlank() && username == null,
                    )
                }
            },
            confirmButton = {
                Button(enabled = username != null, onClick = {
                    val u = username ?: return@Button
                    scope.launch {
                        Graph.repo.updateShopUsername(target.conv_id, u)
                        if (!NotificationActionCache.openShop(ctx, target.pkg, "", u)) {
                            actionNote = "Đã lưu. Không mở được link."
                        }
                    }
                    editingOffer = null
                }) { Text("Lưu và mở") }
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
                val conv = teleConvs.firstOrNull { it.id == offer.conv_id }
                val related = teleConvs.filter {
                    it.app_pkg == offer.pkg && it.is_shop && it.title == offer.shop_name
                }
                val imported = related.singleOrNull { it.thread_key.startsWith("export:") }
                val live = related.singleOrNull { !it.thread_key.startsWith("export:") }
                val target = ShopLinks.https(offer.shop_username) ?: conv?.shop_username.orEmpty().ifBlank {
                    if (conv == live) imported?.shop_username.orEmpty() else ""
                }
                val key = if (conv == imported) live?.thread_key else conv?.thread_key
                actionNote = null
                if (!NotificationActionCache.openShop(ctx, offer.pkg, key.orEmpty(), target)) {
                    usernameInput = ShopLinks.normalize(target, offer.pkg).orEmpty()
                    editingOffer = offer
                }
            },
            onSetUsername = { offer ->
                usernameInput = teleConvs.find { it.id == offer.conv_id }?.shop_username?.let { ShopLinks.normalize(it, offer.pkg) }.orEmpty()
                editingOffer = offer
            },
            onViewThread = onOpenConv,
        )
        return
    }

    val filteredCategories = remember(categories, query) {
        val terms = Folding.fold(query.trim()).split(Regex("""\s+""")).filter { it.isNotBlank() }
        if (terms.isEmpty()) categories
        else categories.mapNotNull { group ->
            val matches = group.offers.filter { offer ->
                val text = Folding.fold(listOf(group.displayName, offer.shop_name, offer.raw_line,
                    ShopRanking.term(offer)).joinToString(" "))
                terms.all { it in text }
            }
            if (matches.isEmpty()) return@mapNotNull null
            val priced = matches.filter(ShopRanking::available)
            group.copy(offers = matches, bestOffer = priced.firstOrNull(),
                shopCount = priced.distinctBy(ShopRanking::seller).size)
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(feed, { feed = true }, { Text("Tin bán") })
            FilterChip(!feed, { feed = false }, { Text("So giá ($realCount)") })
            FilledTonalButton(
                onClick = { showTelePicker = true },
                shape = RoundedCornerShape(20.dp),
            ) { Text("Nguồn") }
        }

        if (actionNote != null) {
            Text(
                actionNote!!,
                style = MaterialTheme.typography.bodySmall,
                color = BrandColors.Primary,
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }

        TelegramLiveStatus(offers)
        SyncUi(teleConvs)
        if (!feed && offers.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item { FilterChip(monthlyOnly, { monthlyOnly = !monthlyOnly }, { Text("Chỉ 1 tháng") }) }
                item { FilterChip(recentOnly, { recentOnly = true }, { Text("7 ngày qua") }) }
                item { FilterChip(!recentOnly, { recentOnly = false }, { Text("Cả lịch sử") }) }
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
            placeholder = { Text("Tìm sản phẩm, dịch vụ hoặc shop") },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    TextButton(onClick = { query = "" }) { Text("✕") }
                }
            },
        )

        Spacer(Modifier.height(10.dp))

        if (feed) {
            SaleFeed(query, onOpenConv)
        } else if (filteredCategories.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(
                    if (monthlyOnly && query.isBlank()) "Không có gói 1 tháng. Bỏ lọc để xem kỳ hạn khác."
                    else if (query.isBlank()) "Chưa có báo giá trong các lượt quét mới."
                    else "Chưa có báo giá khớp với \"$query\".",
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
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                if (best != null) {
                    val unitPriceText = best.price_display + " · " + ShopRanking.term(best)
                    Text(
                        "$unitPriceText",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = BrandColors.Emerald,
                    )
                    Text(
                        "${group.shopCount} shop · ${best.shop_name} · ${TimeFormat.fullTime(best.ts)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = BrandColors.Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    Text(
                        if (group.offers.isEmpty()) "Chưa có báo giá" else "Tin gần nhất đều báo hết",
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
) {
    fun term(o: ShopOffer) = ShopRanking.term(o)
    val terms = category.offers.map { term(it) }.distinct().sortedBy { it != "1 tháng / 30 ngày" }
    var selectedTerm by remember(category.productKey) {
        mutableStateOf(ShopRanking.MONTH.takeIf { category.offers.any { ShopRanking.available(it) && term(it) == ShopRanking.MONTH } })
    }
    LaunchedEffect(terms) {
        if (selectedTerm != null && terms.none { it == selectedTerm }) selectedTerm = null
    }
    val rates by PriceBook.rates.collectAsState()
    var byRoi by remember(category.productKey) { mutableStateOf(false) }
    val now = System.currentTimeMillis()
    val visible = category.offers.filter { selectedTerm == null || term(it) == selectedTerm }
        .sortedWith(compareBy<ShopOffer> { !ShopRanking.available(it) }
            .thenByDescending { if (byRoi) OfficialPrices.match(it, now, rates)?.roi ?: Int.MIN_VALUE else 0 }
            .thenBy { it.price_vnd })
    val lowest = ShopRanking.lowest(visible)
    val sellers = visible.filter(ShopRanking::available).map { ShopRanking.seller(it) }.distinct().size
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
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (sellers > 0) "$sellers shop · giá theo tin gần nhất của từng gói"
                    else if (category.offers.isEmpty()) "Chưa có tin báo giá mới" else "Tin gần nhất đều báo hết",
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
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!byRoi, { byRoi = false }, { Text("Giá thấp nhất") })
            FilterChip(byRoi, { byRoi = true }, { Text("ROI cao nhất") })
        }
        Text("ROI ước tính = (giá hãng − giá shop) / giá shop, trước phí. 1 USD ≈ 25.500đ.",
            style = MaterialTheme.typography.bodySmall, color = BrandColors.Muted)
        Spacer(Modifier.height(6.dp))

        Text(if (lowest == null) "Chưa đủ báo giá tương đương từ 2 shop. Thông tin do shop đăng."
            else "So tổng tiền cùng gói. Chất lượng và tồn kho chưa xác minh.",
            style = MaterialTheme.typography.bodySmall, color = BrandColors.Muted)
        Spacer(Modifier.height(6.dp))
        LazyColumn(
            Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 12.dp),
        ) {
            itemsIndexed(visible, key = { _, o -> o.id }) { idx, offer ->
                val isCheapest = ShopRanking.available(offer) && offer.price_vnd == lowest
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
    val unitPriceText = offer.price_display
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
                        if (isCheapest) "Thấp nhất cùng gói" else "Báo giá $rank",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (isCheapest) Color.White else BrandColors.Ink,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.width(6.dp))
                    Text(TimeFormat.fullTime(offer.ts) + if (System.currentTimeMillis() - offer.ts > 604800000L) " · cũ hơn 7 ngày" else "", modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = BrandColors.Muted)
                    Row {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Gắn link",
                            style = MaterialTheme.typography.labelSmall,
                            color = BrandColors.Primary,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable(onClick = onSetUsername),
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Tin đã lưu",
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
                        append(ShopLinks.source(offer.pkg) + " · ")
                        ShopLinks.host(offer.shop_username)?.let { append("$it · ") }
                        append("Mở chat shop")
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
                    val packInfo = if (offer.price_vnd == 0L) offer.plan_duration else buildString {
                        append(offer.plan_duration.ifBlank { ShopRanking.term(offer) })
                        if (offer.unit_label != "tháng" && offer.unit_qty > 1) append("\n" + offer.unit_price_display)
                    }
                    Text(packInfo, style = MaterialTheme.typography.bodySmall, color = BrandColors.Muted)
                }
            }

            Spacer(Modifier.height(6.dp))
            Text(ShopRanking.stockLabel(offer), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
            Text(com.inboxbrain.app.domain.SaleFilter.quality(offer.raw_line), style = MaterialTheme.typography.bodySmall)
            val rates by PriceBook.rates.collectAsState()
            val ref = OfficialPrices.match(offer, System.currentTimeMillis(), rates)
            if (ref != null) {
                val uri = androidx.compose.ui.platform.LocalUriHandler.current
                Text("Hãng ≈ " + ShopPriceParser.formatVnd(ref.original) +
                    " · ROI " + ref.roi + "%", fontWeight = FontWeight.Bold,
                    color = if (ref.delta > 0) BrandColors.Emerald else BrandColors.Muted)
                Text("Giá hãng · " + TimeFormat.fullTime(ref.at) + " ↗",
                    Modifier.clickable { runCatching { uri.openUri(ref.url) } },
                    style = MaterialTheme.typography.bodySmall, color = BrandColors.Primary)
            } else if (ShopRanking.available(offer)) {
                Text("Chưa có giá hãng tương đương để tính ROI", style = MaterialTheme.typography.bodySmall,
                    color = BrandColors.Muted)
            }
            if (offer.raw_line.isNotBlank()) {
                Text("Trích tin · ${offer.raw_line}", style = MaterialTheme.typography.bodySmall, color = BrandColors.Muted)
            }
        }
    }
}

@Composable
private fun TelegramLiveStatus(rows: List<SourcedOffer>) {
    val diag by NotiDiag.state.collectAsState()
    val ctx = LocalContext.current
    val enabled = listOf(ShopLinks.TELEGRAM, ShopLinks.ZALO).filter { Prefs.isAppEnabled(ctx, it) }.joinToString(" + ") { ShopLinks.source(it) }
    val latest = remember(rows) {
        rows.asSequence().filter {
            !it.source_key.startsWith("export:") && !it.source_message.startsWith("demo_") &&
                ShopPriceParser.isShopSource(it.offer.pkg)
        }.map { it.offer }.sortedByDescending { it.ts }.take(24).toList()
    }
    var expanded by remember { mutableStateOf(false) }
    val label = when {
        enabled.isEmpty() -> "Telegram và Zalo đang tắt trong bộ lọc ứng dụng"
        !diag.listenerConnected -> "Đang chờ kết nối quyền đọc thông báo"
        latest.isEmpty() -> "$enabled · Chưa có giá từ lần quét mới"
        else -> "Giá mới nhất qua ${ShopLinks.source(latest.first().pkg)} · " + TimeFormat.fullTime(latest.first().ts)
    }
    Column(Modifier.fillMaxWidth().clickable { expanded = true }.padding(bottom = 8.dp)) {
        Text(label, color = if (enabled.isNotEmpty() && diag.listenerConnected) BrandColors.Emerald else BrandColors.Muted,
            style = MaterialTheme.typography.labelMedium)
        latest.firstOrNull()?.let {
            Text("${it.shop_name} · ${it.product_name} · ${it.price_display}  ›",
                style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    if (expanded) AlertDialog(
        onDismissRequest = { expanded = false },
        title = { Text("Giá từ Telegram và Zalo") },
        text = {
            LazyColumn(Modifier.heightIn(max = 410.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Text("Chỉ hiện giá đọc được qua thông báo. Tin bị tắt, thiếu nội dung hoặc chỉ có ảnh có thể bị bỏ sót. Có thể kết nối Telegram trong Đồng bộ nền.",
                        style = MaterialTheme.typography.bodySmall)
                }
                items(latest, key = { it.id }) { o ->
                    Column {
                        Text(o.shop_name + " · " + TimeFormat.fullTime(o.ts), fontWeight = FontWeight.SemiBold)
                        Text(listOf(o.product_name, o.plan_duration, o.price_display, ShopRanking.stockLabel(o))
                            .filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { expanded = false }) { Text("Đóng") } }
    )
}

@Composable
private fun SaleFeed(query: String, open: (Long) -> Unit) {
    var limit by remember(query) { mutableIntStateOf(100) }
    val sales by remember(query, limit) { Graph.repo.observeSales(query, limit) }
        .collectAsState(initial = emptyList())
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 18.dp)) {
        if (sales.isEmpty()) item {
            Text(if (query.isBlank()) "Chờ tin rao bán, khuyến mãi và cập nhật kho. Hãy bật xem trước thông báo Zalo và Telegram."
                else "Không có tin bán hàng phù hợp.", color = BrandColors.Muted)
        }
        items(sales, key = { it.message.id }) { sale ->
            val msg = sale.message
            Surface(onClick = { open(msg.conv_id) }, color = Color.White, shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, BrandColors.Border)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("${sale.kind} · ${ShopLinks.source(msg.pkg)} · ${TimeFormat.fullTime(msg.ts)}",
                        style = MaterialTheme.typography.labelMedium, color = BrandColors.Primary)
                    Text(sale.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(msg.body, maxLines = 6, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (sales.size == limit) item {
            TextButton(onClick = { limit += 100 }) { Text("Xem thêm") }
        }
    }
}
