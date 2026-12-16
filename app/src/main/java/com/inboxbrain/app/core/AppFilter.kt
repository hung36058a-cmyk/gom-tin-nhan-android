package com.inboxbrain.app.core

object AppFilter {
    val DEFAULT_ALLOWED_PACKAGES: Set<String> = setOf(
        // Zalo
        "com.zing.zalo",
        // Telegram (ban chinh chu + cac ban Telegram pho bien)
        "org.telegram.messenger",
        "org.telegram.messenger.web",
        "org.telegram.messenger.beta",
        "org.thunderdog.challegram",
        "org.telegram.plus",
        "tw.nekomimi.nekogram",
        "nekox.messenger",
        "com.radolyn.ayugram",
        "com.exteragram.messenger",
        "uz.unnarsx.cherrygram",
        "org.forkgram.messenger",
        "org.vidogram.messenger",
        "org.telegram.BifToGram",
    )

    // Goi he thong chac chan la rac — khong can ghi vao danh sach seen_apps luon
    private val SYSTEM_NOISE_PREFIXES = listOf(
        "com.android.systemui",
        "com.android.providers.",
        "com.android.vending",
        "com.android.settings",
        "com.samsung.android.lool",
        "com.samsung.android.incallui",
        "com.samsung.android.daemonapp",
        "com.samsung.android.app.spage",
        "com.samsung.android.fmm",
        "com.sec.android.app.clockpackage",
        "com.google.android.gms",
        "com.google.android.googlequicksearchbox",
    )

    val FRIENDLY_NAMES: Map<String, String> = mapOf(
        "com.zing.zalo" to "Zalo",
        "com.facebook.orca" to "Messenger",
        "com.facebook.mlite" to "Messenger Lite",
        "jp.naver.line.android" to "LINE",
        "org.telegram.messenger" to "Telegram",
        "org.telegram.messenger.web" to "Telegram",
        "org.thunderdog.challegram" to "Telegram X",
        "com.google.android.gm" to "Gmail",
        "com.samsung.android.email.provider" to "Samsung Email",
        "com.microsoft.office.outlook" to "Outlook",
        "com.yahoo.mobile.client.android.mail" to "Yahoo Mail",
        "com.samsung.android.messaging" to "Tin nhắn Samsung",
        "com.google.android.apps.messaging" to "Tin nhắn Google",
        "com.android.mms" to "Tin nhắn SMS",
        "com.whatsapp" to "WhatsApp",
        "com.whatsapp.w4b" to "WhatsApp Business",
        "com.viber.voip" to "Viber",
        "org.thoughtcrime.securesms" to "Signal",
        "com.Slack" to "Slack",
        "com.microsoft.teams" to "Microsoft Teams",
        "com.discord" to "Discord",
        "com.tencent.mm" to "WeChat",
        "com.kakao.talk" to "KakaoTalk",
    )

    fun friendlyName(pkg: String): String? = FRIENDLY_NAMES[pkg]

    fun isDefaultAllowed(pkg: String): Boolean = pkg in DEFAULT_ALLOWED_PACKAGES

    fun isSystemNoise(selfPkg: String, pkg: String): Boolean {
        if (pkg == selfPkg || pkg == "android") return true
        if (pkg in DEFAULT_ALLOWED_PACKAGES) return false
        return SYSTEM_NOISE_PREFIXES.any { pkg == it || pkg.startsWith(it) }
    }
}
