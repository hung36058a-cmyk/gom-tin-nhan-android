package com.inboxbrain.app.collector

import com.inboxbrain.app.core.AppFilter
import com.inboxbrain.app.domain.ShopPriceParser

/** Android category values, independent of framework classes for JVM tests. */
object MessageFilter {
    fun isGroupChatApp(pkg: String) =
        pkg == "com.zing.zalo" || pkg == "com.facebook.orca" || pkg == "com.facebook.mlite"

    private val noise = setOf(
        "transport", "service", "progress", "call", "missed_call", "alarm", "navigation",
        "promo", "recommendation", "sys", "err", "status", "workout", "location_sharing"
    )
    val musicPackages = setOf(
        "com.maxrave.simpmusic", "com.spotify.music", "com.google.android.apps.youtube.music", "com.google.android.youtube",
        "com.apple.android.music", "com.sec.android.app.music", "com.zing.mp3",
        "com.nct.android", "com.soundcloud.android", "org.videolan.vlc"
    )
    private val mediaChannel = Regex("""(?:^|[._ -])(?:playback|music|media_player|audio_player|player)(?:$|[._ -])""",
        RegexOption.IGNORE_CASE)

    fun accept(
        pkg: String, category: String?, template: String?, channel: String?,
        hasMediaSession: Boolean, hasMessages: Boolean, hasReply: Boolean,
    ): Boolean {
        if (hasMediaSession || pkg in musicPackages || template?.contains("MediaStyle") == true ||
            template?.contains("DecoratedMediaCustomViewStyle") == true ||
            template?.contains("CallStyle") == true || category in noise && !(category == "status" && isGroupChatApp(pkg) && hasMessages)
        ) return false
        if (mediaChannel.containsMatchIn(channel.orEmpty()) && !hasMessages && !hasReply) return false
        if (hasMessages || hasReply || category == "msg" || category == "email" || template?.endsWith("MessagingStyle") == true) return true
        // Telegram broadcasts and some SMS clients omit both category and reply actions.
        return (category.isNullOrBlank() || category == "social") &&
            (ShopPriceParser.isTelegram(pkg) || AppFilter.isDefaultAllowed(pkg))
    }
}
