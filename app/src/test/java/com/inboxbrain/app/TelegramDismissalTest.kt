package com.inboxbrain.app

import com.inboxbrain.app.collector.Extracted
import com.inboxbrain.app.collector.TelegramDismissal
import org.junit.Assert.*
import org.junit.Test

class TelegramDismissalTest {
    private val pkg = "org.telegram.messenger"
    private val bot = Extracted(pkg, "Bot A", null, "Spotify 35k", 1L, false, false)
    private val hidden = setOf(requireNotNull(TelegramDismissal.key(pkg, bot.title)))

    @Test fun zaloSelectionIsScoped() {
        val z = bot.copy(pkg = "com.zing.zalo", title = "Cộng đồng: Shop A")
        val keys = setOf(requireNotNull(TelegramDismissal.key(z.pkg, z.title)))
        assertTrue(TelegramDismissal.shouldHide(z.pkg, listOf(z), keys))
        assertNull(TelegramDismissal.key(z.pkg, "Zalo"))
        assertFalse(TelegramDismissal.shouldHide(z.pkg, listOf(z.copy(title = "Shop A")), keys))
        assertFalse(TelegramDismissal.shouldHide(z.pkg, listOf(z, z.copy(title = "Bạn")), keys))
        assertFalse(TelegramDismissal.shouldHide(pkg, listOf(z.copy(pkg = pkg)), keys))
    }

    @Test fun onlyExplicitSelections() {
        assertFalse(TelegramDismissal.shouldHide(pkg, listOf(bot), emptySet()))
        assertTrue(TelegramDismissal.shouldHide(pkg, listOf(bot, bot.copy(title = "Bot A (2 messages)")), hidden))
        assertFalse(TelegramDismissal.shouldHide(pkg, listOf(bot.copy(title = "Bột A")), hidden))
        assertFalse(TelegramDismissal.shouldHide(pkg, listOf(bot.copy(title = "Bot B")), hidden))
        assertNotEquals(hidden.first(), TelegramDismissal.key("org.telegram.plus", "Bot A"))
    }

    @Test fun keepAmbiguousNotifications() {
        assertNull(TelegramDismissal.key("com.example.sms", "Bot A"))
        assertNull(TelegramDismissal.key(pkg, null))
        assertNull(TelegramDismissal.key(pkg, "Telegram"))
        assertFalse(TelegramDismissal.shouldHide(pkg, emptyList(), hidden))
        assertFalse(TelegramDismissal.shouldHide(pkg, listOf(bot.copy(collapsed = true)), hidden))
        assertFalse(TelegramDismissal.shouldHide(pkg, listOf(bot, bot.copy(title = "Lan")), hidden))
    }
}
