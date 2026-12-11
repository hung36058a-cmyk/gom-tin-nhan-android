package com.inboxbrain.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File

// Chay o process :crash de van song khi process chinh crash.
class CrashActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val trace = File(filesDir, "crash.txt").takeIf { it.exists() }?.readText().orEmpty()
        setContent { MaterialTheme { CrashScreen(trace) } }
    }
}

@Composable
fun CrashScreen(trace: String) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Text("Ứng dụng vừa gặp lỗi", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        Text(
            "Bấm \"Chép lỗi\" rồi dán gửi lại cho tôi (hoặc chụp màn hình) — tôi sửa ngay.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(12.dp))
        Row2(trace)
        Spacer(Modifier.height(12.dp))
        SelectionContainer {
            Text(
                trace.ifBlank { "(không có nội dung lỗi)" },
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
            )
        }
    }
}

@Composable
private fun Row2(trace: String) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.foundation.layout.Row {
        Button(onClick = {
            val cm = ctx.getSystemService("clipboard") as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("gomtinnhan_crash", trace))
        }) { Text("Chép lỗi") }
        Spacer(Modifier.width(8.dp))
        OutlinedButton(onClick = {
            ctx.startActivity(Intent(ctx, MainActivity::class.java))
            (ctx as? android.app.Activity)?.finish()
        }) { Text("Mở lại app") }
    }
}
