package com.inboxbrain.app.collector

import com.inboxbrain.app.work.ShopSync
import org.junit.Assert.*
import org.junit.Test

class GroupMessagesTest {
    private val messenger = "com.facebook.orca"
    private fun summary(line: String) =
        requireNotNull(GroupMessages.fromLine(messenger, "Messenger", line, true, 23L, ""))

    @Test fun messengerGroupAndAuthor() {
        val row = summary("An trong nhóm Lớp 1: 8 giờ nhé")
        assertEquals("Lớp 1", row.title)
        assertEquals("An", row.sender)
        assertEquals("8 giờ nhé", row.body)
        assertFalse(row.isOutgoing)
        val nested = summary("Lớp 1: An: 8 giờ nhé")
        assertEquals(row, nested)
    }

    @Test fun zaloRetainsNamedGroupAndUnprefixedLines() {
        val row = GroupMessages.fromLine("com.zing.zalo", "Hội bạn", "Minh: Chào", true, 10, "")!!
        assertEquals("Hội bạn", row.title)
        assertEquals("Minh", row.sender)
        assertEquals("Chào", row.body)
        assertEquals("Hẹn gặp lại", summary("Hẹn gặp lại").body)
        assertTrue(summary("Bạn có 3 tin nhắn mới").collapsed)
        assertFalse(summary("An: 3 tin nhắn là đủ").collapsed)
        assertNull(GroupMessages.fromLine(messenger, "Messenger", " ", true, 23L, ""))
    }

    @Test fun onlyCoveredRowsAreDropped() {
        val a = summary("Lan in A: OK")
        val b = summary("Lan in B: OK")
        val c = summary("Minh in A: OK")
        val rows = listOf(a, b, c, a)
        assertEquals(rows, GroupMessages.uncovered(rows, emptyList()))
        assertEquals(listOf(b, c, a), GroupMessages.uncovered(rows, listOf(a.copy(ts = 20L))))
        assertEquals(listOf(c, a), GroupMessages.fresh(rows, listOf(a.copy(ts = 12L), b)))
        assertTrue(GroupMessages.fresh(rows, rows).isEmpty())
    }

    @Test fun keepRealChatButRejectMediaAndCalls() {
        fun accepted(category: String, media: Boolean = false) =
            MessageFilter.accept("com.zing.zalo", category, null, null, media, true, false)
        assertTrue(accepted("status"))
        assertTrue(accepted("msg"))
        assertFalse(accepted("call"))
        assertFalse(accepted("transport"))
        assertFalse(accepted("msg", true))
        assertFalse(MessageFilter.accept(messenger, "msg", null, null, false, true, true))
        assertFalse(MessageFilter.accept("example.chat", "msg", null, null, false, false, false))
        assertFalse(MessageFilter.accept("example.chat", null, null, null, false, false, false))
    }

    @Test fun onlyShopBackfillShouldRun() {
        assertEquals(100L, ShopSync.INTERVAL_MINUTES)
        assertFalse(ShopSync.isCurrent(setOf("shop-prices-15m", "inbox_digest_75m")))
        assertTrue(ShopSync.isCurrent(setOf("sales-backfill-100m")))
    }
}
