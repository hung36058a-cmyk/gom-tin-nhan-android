package com.inboxbrain.app.domain

import com.inboxbrain.app.core.Folding

/** A null payload represents a plain Telegram reply key, never a web app or a payment. */
data class MenuKey(val message: Long, val label: String, val payload: String? = null) {
    val back = MenuRules.isBack(label)
    val safe = if (payload == null) MenuRules.allowsReply(label) else MenuRules.allows(label, payload)
    val id = MenuRules.caption(label) to payload
}

class MenuWalk(private val offset: Int, private val limit: Int = 26) {
    data class Page(val buttons: List<MenuKey>, val content: String = "") {
        val keys = buttons.filter { it.safe }.distinctBy { it.id }
        val signature = keys.map { it.id }
    }
    private class Frame(var page: Page, val context: String) {
        val used = mutableSetOf<Pair<String, String?>>()
    }
    var opened = 0
        private set
    var missing = 0
        private set
    var limited = false
        private set

    /** Rebind after bot edits, return via the live back button, and resume unvisited siblings.
     * If the bot sends a new message the old parent must still exist before its keys can be used.
     */
    suspend fun run(root: Page, select: suspend (MenuKey, String) -> Page?) {
        val stack = mutableListOf(Frame(root, ""))
        val seenPages = mutableSetOf(root.signature to root.content)
        var steps = 0
        while (stack.isNotEmpty()) {
            val frame = stack.last()
            val options = frame.page.keys.filterNot { it.back }
            val next = if (options.isEmpty()) null else options.indices.asSequence()
                .map { options[(it + offset.mod(options.size)) % options.size] }.firstOrNull { it.id !in frame.used }
            val returning = next == null || stack.size >= 8
            if (returning && stack.size == 1) break
            if (steps >= limit) { limited = true; break }
            if (returning && next != null) limited = true
            val key = if (returning) frame.page.keys.firstOrNull { it.back } else next
            if (key == null) {
                stack.removeAt(stack.lastIndex)
                continue
            }
            steps++
            frame.used.add(key.id)
            val context = when {
                returning -> stack[stack.lastIndex - 1].context
                ShopPriceParser.hasProduct(key.label) -> key.label
                else -> frame.context
            }
            val response = select(key, context)
            if (response == null) {
                missing++
                if (returning) stack.removeAt(stack.lastIndex)
                continue
            }
            if (!returning) opened++
            val paging = MenuRules.caption(key.label).let {
                it.startsWith("trang ") || it.startsWith("page ") || it.startsWith("next") ||
                    it.startsWith("tiep") || it == "xem them" || it == "more"
            }
            if (paging && response.keys.isNotEmpty() && seenPages.add(response.signature to response.content)) {
                // The same "next" key can be reused on every page. Keep only the most recent page.
                if (frame.page.signature == response.signature) {
                    frame.page = response
                    frame.used.clear()
                    continue
                }
            }
            val ancestor = stack.indexOfLast { it.page.signature == response.signature &&
                (returning || it.page.content == response.content || it.page.signature.size > 1) }
            when {
                returning || ancestor >= 0 -> {
                    val index = if (ancestor >= 0 && (!returning || ancestor < stack.lastIndex))
                        ancestor else stack.lastIndex - 1
                    while (stack.lastIndex > index) stack.removeAt(stack.lastIndex)
                    if (response.keys.isNotEmpty()) stack.last().page = response
                }
                response.keys.isNotEmpty() -> stack.add(Frame(response, context))
            }
        }
    }
}

object MenuQuotes {
    private val money = Regex("""(?i)(?:[$₫]|\d\s*(?:k\b|vnd|usd|đ|dong\b))""")
    private val sensitive = Regex("""\b(?:so du|nap tien|tai khoan cua ban|don hang|xac nhan|ma otp|thanh toan|deposit|balance|checkout|payment|your order)\b""")
    fun extract(text: String, context: String): String? {
        if (text.isBlank()) return null
        val lines = text.lines().map { it.trim() }.filter {
            it.isNotEmpty() && !sensitive.containsMatchIn(Folding.fold(it))
        }
        val name = context.takeIf { ShopPriceParser.hasProduct(it) && MenuRules.allowsReply(it) }
        val rows = lines.filter { money.containsMatchIn(it) && ShopPriceParser.hasProduct(it) }
        val clean = when {
            rows.isNotEmpty() && (rows.size > 1 || lines.any { '?' in it } || lines.count { ShopPriceParser.hasProduct(it) } > 1) ->
                rows.joinToString("\n")
            else -> lines.filterNot { '?' in it }.joinToString("\n")
        }
        val quote = if (!ShopPriceParser.hasProduct(clean) && name != null) {
            val prices = clean.lines().filter { money.containsMatchIn(it) }
            if (prices.isEmpty()) return null
            prices.joinToString("\n") { "$name · $it" }
        } else clean
        return quote.takeIf { money.containsMatchIn(it) && ShopPriceParser.hasProduct(it) }
    }
}
