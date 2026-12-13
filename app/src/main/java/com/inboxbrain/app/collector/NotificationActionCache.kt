package com.inboxbrain.app.collector

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import com.inboxbrain.app.domain.TelegramShopLink
import com.inboxbrain.app.domain.ShopLinks
import com.inboxbrain.app.domain.ShopPriceParser
import java.util.concurrent.ConcurrentHashMap

data class CachedNotiAction(
    val contentIntent: PendingIntent?,
    val replyAction: Notification.Action?,
    val remoteInput: RemoteInput?,
    val ts: Long,
)

// Giu tam PendingIntent (mo dung khung chat) va RemoteInput (tra loi nhanh chinh chu Android)
// trong RAM khi thong bao moi den — CHI dung khi user chu dong bam nut, KHONG BAO GIO tu gui.
object NotificationActionCache {
    private val cache = ConcurrentHashMap<String, CachedNotiAction>()

    fun put(threadKey: String, notification: Notification, ts: Long) {
        var replyAct: Notification.Action? = null
        var replyInput: RemoteInput? = null
        notification.actions?.forEach { act ->
            val ri = act.remoteInputs?.firstOrNull { it.allowFreeFormInput }
            if (ri != null && replyAct == null) {
                replyAct = act
                replyInput = ri
            }
        }
        cache[threadKey] = CachedNotiAction(
            contentIntent = notification.contentIntent,
            replyAction = replyAct,
            remoteInput = replyInput,
            ts = ts,
        )
    }

    fun hasQuickReply(threadKey: String): Boolean {
        val c = cache[threadKey] ?: return false
        return c.replyAction?.actionIntent != null && c.remoteInput != null
    }

    // Chi goi sau khi user da bam "Duyet & Gui" trong tab Nhap
    fun sendApprovedReply(ctx: Context, threadKey: String, replyText: String): Boolean {
        val c = cache[threadKey] ?: return false
        val actionIntent = c.replyAction?.actionIntent ?: return false
        val remoteInput = c.remoteInput ?: return false
        return try {
            val intent = Intent()
            val bundle = Bundle().apply { putCharSequence(remoteInput.resultKey, replyText) }
            RemoteInput.addResultsToIntent(arrayOf(remoteInput), intent, bundle)
            actionIntent.send(ctx, 0, intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    // A successful dispatch opens a specific chat. Never launch just the app for a shop.
    fun openShop(ctx: Context, pkg: String, threadKey: String, target: String): Boolean {
        val url = ShopLinks.https(target)
        val link = url ?: if (ShopPriceParser.isTelegram(pkg)) TelegramShopLink.uri(target) else null
        if (link != null) {
            try {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).apply {
                    val app = when (ShopLinks.host(link)) {
                        "zalo.me" -> ShopLinks.ZALO
                        "t.me", "telegram.me" -> if (ShopPriceParser.isTelegram(pkg)) pkg else ShopLinks.TELEGRAM
                        else -> if (url == null) pkg else null
                    }
                    if (app != null && (url == null || Intent(Intent.ACTION_VIEW, data).setPackage(app).resolveActivity(ctx.packageManager) != null)) {
                        setPackage(app)
                    }
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                })
                return true
            } catch (_: android.content.ActivityNotFoundException) {
                // The installed client may not support this URI. Try the original notification.
            } catch (_: SecurityException) {
                // Some clients restrict external activities.
            }
        }
        if (link != null) return false
        val action = cache[threadKey]?.contentIntent ?: return false
        return try {
            action.send()
            true
        } catch (_: PendingIntent.CanceledException) {
            false
        }
    }

    // Mo thang dung shop / hoi thoai tren app goc (uu tien t.me/username -> contentIntent -> mo app)
    fun openConversation(
        ctx: Context,
        pkg: String,
        threadKey: String,
        shopUsername: String = "",
        fallbackCopyText: String? = null,
    ): String {
        val cleanUser = shopUsername.trim().removePrefix("@")
            .removePrefix("https://t.me/").removePrefix("http://t.me/").removePrefix("t.me/")
            .substringBefore("/").substringBefore("?").trim()

        // 1) Neu la shop Telegram co @username -> mo thang t.me/<username> (chay duoc ca khi thong bao da cu)
        if (cleanUser.isNotBlank() && pkg.contains("telegram", ignoreCase = true)) {
            try {
                val uri = Uri.parse("https://t.me/$cleanUser")
                val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    setPackage(pkg)
                }
                ctx.startActivity(intent)
                return "Đang mở @$cleanUser trên Telegram..."
            } catch (_: Exception) {
                try {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/$cleanUser"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    ctx.startActivity(intent)
                    return "Đang mở @$cleanUser..."
                } catch (_: Exception) {}
            }
        }

        // 2) Thu mo dung khung chat bang PendingIntent tu thong bao goc
        val cached = cache[threadKey]
        if (cached?.contentIntent != null) {
            try {
                cached.contentIntent.send()
                return "Đang mở đúng cuộc trò chuyện..."
            } catch (_: Exception) {}
        }

        // 3) Du phong: chep ten shop / noi dung vao clipboard roi mo app goc
        if (!fallbackCopyText.isNullOrBlank()) {
            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("inboxbrain_copy", fallbackCopyText))
        }
        val launch = ctx.packageManager.getLaunchIntentForPackage(pkg)
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(launch)
            return if (!fallbackCopyText.isNullOrBlank()) {
                "Đã mở app & chép sẵn nội dung vào bộ nhớ tạm."
            } else {
                "Đang mở app..."
            }
        }
        return "Không tìm thấy app đích trên máy."
    }
}
