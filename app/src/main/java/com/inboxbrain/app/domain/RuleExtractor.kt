package com.inboxbrain.app.domain

import com.inboxbrain.app.core.Folding

object TaskType {
    const val DEADLINE = "DEADLINE"
    const val MONEY = "MONEY"
    const val ADDRESS = "ADDRESS"
    const val ORDER = "ORDER"
    const val REPLY = "REPLY"

    fun label(type: String): String = when (type) {
        DEADLINE -> "Lịch / Hạn chót"
        MONEY -> "Tiền / CK"
        ADDRESS -> "Địa chỉ"
        ORDER -> "Đơn hàng"
        REPLY -> "Cần trả lời"
        else -> type
    }

    fun badge(type: String): String = when (type) {
        DEADLINE -> "⏰"
        MONEY -> "💰"
        ADDRESS -> "📍"
        ORDER -> "📦"
        REPLY -> "💬"
        else -> "•"
    }
}

data class ExtractedRule(
    val type: String,
    val highlight: String,
)

// Bo boc viec bang regex + luat (chay tuc thi, khong can AI, khong ton pin).
// Ho tro tieng Viet co dau + khong dau + tu khoa tieng Anh thong dung.
object RuleExtractor {

    // Bo qua ma OTP / xac thuc / quang cao tu dong de tab Viec can lam sach se
    private val otpOrSpamRe = Regex(
        "\\b(?:otp|ma xac thuc|ma xac nhan|verification code|security code|one[- ]time password|" +
            "khong chia se ma|do not share this code|unsubscribe|huy dang ky)\\b",
        RegexOption.IGNORE_CASE,
    )

    // 1) DEADLINE / LICH HEN
    private val timeRe = Regex(
        "\\b(?:(?:[01]?\\d|2[0-3])\\s*(?:h|gio|g)\\s*(?:[0-5]\\d|ruoi|kem\\s*[0-5]?\\d)?|" +
            "(?:[01]?\\d|2[0-3]):[0-5]\\d(?:\\s*(?:am|pm|sang|trua|chieu|toi))?)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val dateRe = Regex(
        "\\b(?:ngay\\s+[0-3]?\\d(?:[/-][01]?\\d(?:[/-]\\d{2,4})?)?|" +
            "[0-3]?\\d[/-][01]?\\d(?:[/-]\\d{2,4})?)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val deadlineCueRe = Regex(
        "\\b(?:deadline|han chot|han nop|han cuoi|truoc ngay|truoc luc|truoc \\d|" +
            "cham nhat|hop|lich hop|hen gap|cuoc hen|nhac lich|nop bai|nop bao cao|" +
            "gui truoc|sang mai|chieu mai|toi mai|ngay mai|tuan sau|cuoi tuan|" +
            "thu\\s*[2-7]|chu nhat|t[2-7]\\s+tuan)\\b",
        RegexOption.IGNORE_CASE,
    )

    // 2) TIEN / CHUYEN KHOAN
    private val moneyAmountRe = Regex(
        "\\b(?:" +
            "\\d{1,3}(?:[.,]\\d{3})+(?:\\s*(?:d|dong|vnd))?|" +
            "\\d+(?:[.,]\\d+)?\\s*(?:trieu|tr|cu|nghin|ngan|vnd|dong|usd)|" +
            "\\d+tr\\d+|" +
            "\\d{2,5}\\s*k|" +
            "\\d+[.,]\\d+\\s*k" +
            ")\\b",
        RegexOption.IGNORE_CASE,
    )
    private val moneyCueRe = Regex(
        "\\b(?:chuyen khoan|ck|stk|so tai khoan|thanh toan|thu ho|cod|" +
            "tien coc|dat coc|tong tien|hoa don|cong no|tra tien|gui tien|" +
            "vietcombank|techcombank|mbbank|mb bank|acb|bidv|vpbank|tpbank|" +
            "vietinbank|agribank|sacombank|momo|zalopay)\\b",
        RegexOption.IGNORE_CASE,
    )

    // 3) DIA CHI / GIAO NHAN
    private val addressCueRe = Regex(
        "(?:\\b(?:dia chi|d/c|dc:|so nha|giao toi|giao den|giao ve|ship toi|ship den|ship ve|gui ve dia chi)\\b|" +
            "\\bso\\s+\\d+[a-z]?(?:/\\d+)*\\s+(?:duong|ngo|hem|ngach|pho)\\b|" +
            "\\b(?:duong|ngo|hem|phuong|quan|chung cu|toa nha)\\s+[a-z0-9]{2,})",
        RegexOption.IGNORE_CASE,
    )

    // 4) DON HANG / MA VAN DON
    private val trackingCodeRe = Regex(
        "\\b(?:spxvn|spx|ghn|ghtk|jnt|vtp|vnpost|ninjavan|best)[a-z0-9]{5,}\\b",
        RegexOption.IGNORE_CASE,
    )
    private val orderCueRe = Regex(
        "\\b(?:don hang|ma don|ma van don|van don|tracking|shipper|buu ta|" +
            "dang giao hang|giao hang thanh cong|da dat hang|xac nhan don|don #\\w+)\\b",
        RegexOption.IGNORE_CASE,
    )

    // 5) TIN HOI CAN TRA LOI
    private val replyCueRe = Regex(
        "(?:\\?|\\b(?:khong|ko|khum|chua|nhe|nha|nhi)\\s*$|\\b(?:duoc khong|dc ko|dc khong|" +
            "ok khong|ok ko|on khong|on ko|bao lai|phan hoi|xac nhan giup|gui giup|" +
            "check giup|xem giup|tra loi giup|khi nao|may gio|bao gio|o dau|bao nhieu|chua vay|sao roi)\\b)",
        RegexOption.IGNORE_CASE,
    )

    fun extract(
        body: String,
        isOutgoing: Boolean,
        collapsed: Boolean,
    ): List<ExtractedRule> {
        val raw = body.trim()
        if (raw.length < 3 || collapsed) return emptyList()

        val folded = Folding.fold(raw)
        if (otpOrSpamRe.containsMatchIn(folded)) return emptyList()

        val out = mutableListOf<ExtractedRule>()

        // 1. Deadline / Lich hen
        val timeMatch = timeRe.find(folded)
        val dateMatch = dateRe.find(folded)
        val dlCue = deadlineCueRe.find(folded)
        if (dlCue != null || (timeMatch != null && dateMatch != null) || (timeMatch != null && raw.length >= 8)) {
            val parts = listOfNotNull(
                dlCue?.let { prettyVietnameseCue(extractRawSpan(raw, it.range, it.value)) }
                    ?.takeIf { it != timeMatch?.value && it != dateMatch?.value },
                timeMatch?.let { extractRawSpan(raw, it.range, it.value) },
                dateMatch?.let { extractRawSpan(raw, it.range, it.value) },
            ).distinct()
            val highlight = if (parts.isNotEmpty()) {
                parts.joinToString(" · ")
            } else {
                "Có lịch hẹn / hạn chót"
            }
            out += ExtractedRule(TaskType.DEADLINE, highlight.take(64))
        }

        // 2. Tien / Chuyen khoan
        val amtMatch = moneyAmountRe.find(folded)
        val moneyCue = moneyCueRe.find(folded)
        if (amtMatch != null || (moneyCue != null && folded.any { it.isDigit() })) {
            val rawAmt = amtMatch?.let { extractRawSpan(raw, it.range, it.value) }
            val rawCue = moneyCue?.let { prettyVietnameseCue(extractRawSpan(raw, it.range, it.value)) }
            val h = when {
                rawAmt != null && rawCue != null -> "$rawAmt ($rawCue)"
                rawAmt != null -> rawAmt
                else -> rawCue!!
            }
            out += ExtractedRule(TaskType.MONEY, h.take(64))
        }

        // 3. Dia chi / Giao nhan
        val addrMatch = addressCueRe.find(folded)
        if (addrMatch != null) {
            val snippet = sliceAround(raw, addrMatch.range.first, 56)
            out += ExtractedRule(TaskType.ADDRESS, snippet)
        }

        // 4. Don hang / Van don
        val trackMatch = trackingCodeRe.find(folded)
        val orderCue = orderCueRe.find(folded)
        if (trackMatch != null || orderCue != null) {
            val h = trackMatch?.value?.uppercase()
                ?: sliceAround(raw, orderCue!!.range.first, 48)
            out += ExtractedRule(TaskType.ORDER, h.take(64))
        }

        // 5. Tin hoi can tra loi (chi ap dung cho tin den tu nguoi khac)
        if (!isOutgoing && raw.length >= 4 && replyCueRe.containsMatchIn(folded)) {
            val preview = if (raw.length > 60) raw.take(57) + "..." else raw
            out += ExtractedRule(TaskType.REPLY, preview)
        }

        return out
    }

    // Anh xa khoang ky tu tu chuoi khong dau ve dung chuoi tieng Viet co dau ban dau
    private fun extractRawSpan(raw: String, foldedRange: IntRange, fallback: String): String {
        if (raw.length == Folding.fold(raw).length) {
            val s = foldedRange.first.coerceIn(0, raw.length)
            val e = (foldedRange.last + 1).coerceIn(s, raw.length)
            val sub = raw.substring(s, e).trim()
            if (sub.isNotBlank()) return sub
        }
        return fallback
    }

    private fun prettyVietnameseCue(cue: String): String = when (Folding.fold(cue).trim()) {
        "chuyen khoan", "ck" -> "chuyển khoản"
        "stk", "so tai khoan" -> "số tài khoản"
        "thanh toan" -> "thanh toán"
        "thu ho" -> "thu hộ"
        "tien coc", "dat coc" -> "tiền cọc"
        "tong tien" -> "tổng tiền"
        "hoa don" -> "hóa đơn"
        "cong no" -> "công nợ"
        "sang mai" -> "sáng mai"
        "chieu mai" -> "chiều mai"
        "toi mai" -> "tối mai"
        "ngay mai" -> "ngày mai"
        "tuan sau" -> "tuần sau"
        "cuoi tuan" -> "cuối tuần"
        "han chot" -> "hạn chót"
        "han nop" -> "hạn nộp"
        "cham nhat" -> "chậm nhất"
        "hop" -> "họp"
        "lich hop" -> "lịch họp"
        "hen gap" -> "hẹn gặp"
        "chu nhat" -> "Chủ nhật"
        else -> cue
    }

    private fun sliceAround(raw: String, approxStart: Int, maxLen: Int): String {
        val start = approxStart.coerceIn(0, (raw.length - 1).coerceAtLeast(0))
        val end = (start + maxLen).coerceAtMost(raw.length)
        val sub = raw.substring(start, end).trim()
        return if (end < raw.length) "$sub..." else sub
    }
}
