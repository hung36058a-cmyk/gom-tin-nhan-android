package com.inboxbrain.app.collector

import com.inboxbrain.app.core.Folding
import com.inboxbrain.app.domain.ShopPriceParser

object TelegramDismissal {
    // Use exact normalized names, preserving accents and case. Never infer consent from a price.
    fun key(pkg: String, title: String?): String? {
        val name = ThreadNormalizer.normalizeTitle(title, pkg)
        if (!ShopPriceParser.isShopSource(pkg) || name.equals("Zalo", true) || name == pkg || name.equals("Telegram", true)) return null
        return Folding.sha256("$pkg|$name")
    }

    fun shouldHide(pkg: String, items: List<Extracted>, hidden: Set<String>): Boolean {
        if (hidden.isEmpty() || items.isEmpty()) return false
        val selected = key(pkg, items.first().title) ?: return false
        return selected in hidden && items.all {
            it.pkg == pkg && !it.collapsed && key(pkg, it.title) == selected
        }
    }
}
