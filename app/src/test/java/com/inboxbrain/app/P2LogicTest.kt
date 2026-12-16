package com.inboxbrain.app

import com.inboxbrain.app.collector.ThreadNormalizer
import com.inboxbrain.app.core.AppFilter
import com.inboxbrain.app.data.db.Conversation
import com.inboxbrain.app.data.db.TaskItem
import com.inboxbrain.app.domain.DigestBuilder
import com.inboxbrain.app.domain.RuleExtractor
import com.inboxbrain.app.domain.TaskType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class P2LogicTest {

    @Test
    fun threadNormalizerStripsCountBadgesAndMergesKeys() {
        val t1 = ThreadNormalizer.normalizeTitle("Nhóm Dự Án (3 tin nhắn)", "com.zing.zalo")
        val t2 = ThreadNormalizer.normalizeTitle("Nhóm Dự Án", "com.zing.zalo")
        assertEquals("Nhóm Dự Án", t1)
        assertEquals(
            ThreadNormalizer.threadKey("com.zing.zalo", t1),
            ThreadNormalizer.threadKey("com.zing.zalo", t2),
        )
    }

    @Test
    fun threadNormalizerSplitsInlineSenderForGroups() {
        val split = ThreadNormalizer.splitInlineSender("Nhóm Gia Đình", "Nhóm Gia Đình", "Minh: Mai họp 9h nhé")
        assertEquals("Minh", split.sender)
        assertEquals("Mai họp 9h nhé", split.body)

        // Khong tach khi la gio 14:30 hoac tu khoa
        val noSplit = ThreadNormalizer.splitInlineSender("Anh Nam", "Anh Nam", "Địa chỉ: 12 Lê Lợi")
        assertEquals("Anh Nam", noSplit.sender)
        assertEquals("Địa chỉ: 12 Lê Lợi", noSplit.body)
    }

    @Test
    fun ruleExtractorDetectsAllFiveCategories() {
        val dl = RuleExtractor.extract("Nhớ gửi báo cáo trước 17h ngày mai 20/12 nhé", isOutgoing = false, collapsed = false)
        assertTrue(dl.any { it.type == TaskType.DEADLINE })
        assertTrue(dl.any { it.type == TaskType.REPLY })

        val money = RuleExtractor.extract("Bạn chuyển khoản giúp mình 500k vào STK 1903456789 Techcombank", isOutgoing = false, collapsed = false)
        val moneyRule = money.firstOrNull { it.type == TaskType.MONEY }
        assertTrue(moneyRule != null)
        assertTrue(moneyRule!!.highlight.contains("chuyển khoản"))

        val addr = RuleExtractor.extract("Ship tới địa chỉ số 12 đường Nguyễn Huệ, Quận 1 nha", isOutgoing = false, collapsed = false)
        assertTrue(addr.any { it.type == TaskType.ADDRESS })

        val order = RuleExtractor.extract("Đơn hàng mã vận đơn SPXVN049281726 đang giao hôm nay", isOutgoing = false, collapsed = false)
        assertTrue(order.any { it.type == TaskType.ORDER })
    }

    @Test
    fun ruleExtractorSkipsOtpAndOutgoingReply() {
        val otp = RuleExtractor.extract("Mã OTP xác thực của bạn là 482910. Không chia sẻ mã này.", isOutgoing = false, collapsed = false)
        assertTrue(otp.isEmpty())

        val outgoingQuestion = RuleExtractor.extract("Tối nay ăn gì bạn ơi?", isOutgoing = true, collapsed = false)
        assertFalse(outgoingQuestion.any { it.type == TaskType.REPLY })
    }

    @Test
    fun appFilterDefaultsBlockSystemNoiseAndAllowMessaging() {
        assertTrue(AppFilter.isDefaultAllowed("com.zing.zalo"))
        assertFalse(AppFilter.isDefaultAllowed("com.facebook.orca"))
        assertFalse(AppFilter.isDefaultAllowed("com.google.android.gm"))
        assertFalse(AppFilter.isDefaultAllowed("com.samsung.android.messaging"))

        assertFalse(AppFilter.isDefaultAllowed("com.shopee.vn"))
        assertTrue(AppFilter.isSystemNoise("com.inboxbrain.app", "com.android.systemui"))
        assertTrue(AppFilter.isSystemNoise("com.inboxbrain.app", "com.samsung.android.lool"))
        assertFalse(AppFilter.isSystemNoise("com.inboxbrain.app", "com.android.mms"))
    }

    @Test
    fun digestBuilderSummarizesUnreadAndTasks() {
        val convs = listOf(
            Conversation(id = 1, app_pkg = "com.zing.zalo", thread_key = "k1", title = "Lan", last_ts = 1000L, unread_count = 3),
            Conversation(id = 2, app_pkg = "com.facebook.orca", thread_key = "k2", title = "Minh", last_ts = 2000L, unread_count = 2),
        )
        val tasks = listOf(
            TaskItem(id = 1, conv_id = 1, msg_id = 10, pkg = "com.zing.zalo", conv_title = "Lan", sender = "Lan", type = TaskType.DEADLINE, highlight = "hop 9h", snippet = "Mai hop 9h", ts = 1000L),
            TaskItem(id = 2, conv_id = 2, msg_id = 11, pkg = "com.facebook.orca", conv_title = "Minh", sender = "Minh", type = TaskType.REPLY, highlight = "Ok không?", snippet = "Ok không?", ts = 2000L),
        )
        val summary = DigestBuilder.build(convs, tasks) { pkg -> AppFilter.friendlyName(pkg) ?: pkg }
        assertEquals(5, summary.totalUnreadMessages)
        assertEquals(1, summary.actionTasks.size)
        assertEquals(1, summary.replyTasks.size)
        assertTrue(summary.headline.contains("5 tin chưa đọc"))
        assertTrue(summary.notificationBody.contains("Zalo (3)"))
    }
}
