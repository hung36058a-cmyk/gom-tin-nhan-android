package com.inboxbrain.app.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.inboxbrain.app.collector.NotiCollectorService
import com.inboxbrain.app.core.AppFilter
import com.inboxbrain.app.core.Graph
import com.inboxbrain.app.core.NotiDiag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { InboxBrainTheme { Root() } }
    }
}

@Composable
fun Root() {
    val ctx = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var tab by remember { mutableIntStateOf(0) }
    var openedConvId by remember { mutableStateOf<Long?>(null) }
    var granted by remember {
        mutableStateOf(NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName))
    }

    // Nap san ten cac app nhan tin pho bien tren thread nen -> UI khong bao gio khuc khac do PackageManager IPC
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            AppFilter.DEFAULT_ALLOWED_PACKAGES.forEach { Graph.appName(it) }
        }
    }

    // Tu dong kiem tra lai quyen & xin One UI ket noi lai dich vu moi khi quay lai app
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val nowGranted = NotificationManagerCompat.getEnabledListenerPackages(ctx)
                    .contains(ctx.packageName)
                granted = nowGranted
                if (nowGranted && !NotiDiag.state.value.listenerConnected) {
                    NotiCollectorService.tryRequestRebind(ctx)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Chi dung 3 query COUNT(*) sieu nhe o tang Root thay vi tai hang tram dong -> chuyen tab sieu muot!
    val dbState by Graph.dbState.collectAsState()
    val openTaskCount by if (dbState == Graph.DbState.Ready) {
        Graph.repo.observeOpenTaskCount().collectAsState(initial = 0)
    } else {
        remember { mutableIntStateOf(0) }
    }
    val pendingDraftCount by if (dbState == Graph.DbState.Ready) {
        Graph.repo.observePendingDraftCount().collectAsState(initial = 0)
    } else {
        remember { mutableIntStateOf(0) }
    }
    val shopCatCount by if (dbState == Graph.DbState.Ready) {
        Graph.repo.observeShopCategoryCount().collectAsState(initial = 0)
    } else {
        remember { mutableIntStateOf(0) }
    }

    val convId = openedConvId
    if (convId != null) {
        ThreadScreen(
            convId = convId,
            onBack = { openedConvId = null },
            onOpenDrafts = {
                openedConvId = null
                tab = 3
            },
        )
        return
    }

    val tabs = listOf(
        "📥" to "Hộp thư",
        "✅" to if (openTaskCount > 0) "Việc ($openTaskCount)" else "Việc",
        "🛒" to if (shopCatCount > 0) "Shop ($shopCatCount)" else "Shop",
        "✍️" to if (pendingDraftCount > 0) "Nháp ($pendingDraftCount)" else "Nháp",
        "⚙️" to "Cài đặt",
    )

    Scaffold(
        containerColor = BrandColors.Canvas,
        bottomBar = {
            Column {
                HorizontalDivider(color = BrandColors.Border)
                NavigationBar(containerColor = Color.White, tonalElevation = 0.dp) {
                    tabs.forEachIndexed { i, (iconGlyph, title) ->
                        NavigationBarItem(
                            selected = tab == i,
                            onClick = { tab = i },
                            icon = { Text(iconGlyph, fontSize = 18.sp) },
                            label = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        )
                    }
                }
            }
        }
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().padding(12.dp)) {
            when (tab) {
                0 -> InboxScreen(
                    granted = granted,
                    onOpenConv = { openedConvId = it },
                    onOpenTasks = { tab = 1 },
                )
                1 -> TasksScreen(onOpenConv = { openedConvId = it })
                2 -> ShopPriceScreen(onOpenConv = { openedConvId = it })
                3 -> DraftsScreen(onOpenConv = { openedConvId = it })
                4 -> SettingsScreen(
                    granted = granted,
                    onCheck = {
                        granted = NotificationManagerCompat.getEnabledListenerPackages(ctx)
                            .contains(ctx.packageName)
                    },
                )
            }
        }
    }
}
