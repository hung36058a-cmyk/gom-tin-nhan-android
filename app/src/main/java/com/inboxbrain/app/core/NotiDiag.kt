package com.inboxbrain.app.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class NotiDiagState(
    val listenerConnected: Boolean = false,
    val connectedAt: Long = 0L,
    val rawReceived: Int = 0,
    val savedCount: Int = 0,
    val lastError: String? = null,
    val recentLogs: List<String> = emptyList(),
)

// Ghi nhan trang thai song cua NotificationListenerService trong RAM de man Cai dat
// hien ro: da ket noi chua, vua nhan thong bao nao, bi loc hay luu thanh cong, co loi gi khong.
object NotiDiag {
    private val _state = MutableStateFlow(NotiDiagState())
    val state: StateFlow<NotiDiagState> = _state

    private val hm = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    @Synchronized
    private fun nowStr(): String = hm.format(Date())

    fun onConnected(activeCount: Int) {
        val cur = _state.value
        _state.value = cur.copy(
            listenerConnected = true,
            connectedAt = System.currentTimeMillis(),
            recentLogs = (listOf("${nowStr()} ✓ Kết nối dịch vụ (đang có $activeCount thông báo)") + cur.recentLogs).take(15),
        )
    }

    fun onDisconnected() {
        val cur = _state.value
        _state.value = cur.copy(
            listenerConnected = false,
            recentLogs = (listOf("${nowStr()} ⚠ Dịch vụ bị ngắt, đang xin kết nối lại...") + cur.recentLogs).take(15),
        )
    }

    fun onRawReceived() {
        val cur = _state.value
        _state.value = cur.copy(rawReceived = cur.rawReceived + 1)
    }

    fun logEvent(msg: String, saved: Boolean = false) {
        val cur = _state.value
        _state.value = cur.copy(
            savedCount = if (saved) cur.savedCount + 1 else cur.savedCount,
            recentLogs = (listOf("${nowStr()} $msg") + cur.recentLogs).take(15),
        )
    }

    fun logError(err: String) {
        val cur = _state.value
        _state.value = cur.copy(
            lastError = err.take(1500),
            recentLogs = (listOf("${nowStr()} ✕ Lỗi: ${err.lineSequence().firstOrNull().orEmpty().take(90)}") + cur.recentLogs).take(15),
        )
    }
}
