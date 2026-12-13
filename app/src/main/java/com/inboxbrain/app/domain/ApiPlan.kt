package com.inboxbrain.app.domain

import com.inboxbrain.app.core.Folding

// Only advertised terms. No reliability score can be inferred from a shop quote.
internal object ApiPlan {
    private val usage = Regex("""\b(\d+(?:[.,]\d+)?)\s*(trieu|million|[kmb])?\s*(tokens?|requests?|req|luot|calls?|credits?|cre|rpm|tpm|rpd|keys?|slots?|threads?|luong|concurrent|images?|anh|videos?|gb|tb|accounts?|acc)\b""")
    private val period = Regex("""^\s*(?:/|per\s+|moi\s+)\s*(ngay|days?|d|thang|months?|mo|\d+\s*(?:h|gio))\b""")
    private val dollars = Regex("""(?:\$\s*(\d+(?:[.,]\d+)?)|\b(\d+(?:[.,]\d+)?)\s*(?:\$|usd\b))""")
    private val features = Regex("""\b(?:tier\s*\d+|opus|sonnet|haiku|gpt|o[134]|codex|gemini|flash|claude|deepseek|grok|pro|max|plus|mini|ultra|basic|standard|premium|vip|lite|relay|proxy|official|chinh chu|cap san|key|oauth|code|cli|account|acc|token|unlimited|khong gioi han|full model|no bh|khong bh|bh|bao hanh|warranty|shared|share|dung chung|private|dung rieng|ca nhan|input|output|cache|streaming|vision|thinking|context|x\d+|\d+x)\b""")
    private val modelVersion = Regex("""^\s*[- ]?\s*(\d+(?:[.-]\d+)*)(?![\w.]|\s*(?:thang|ngay|months?|days?|usd|tokens?|requests?|credits?|\$))""")
    private val guarantee = Regex("""^\s*[:\-]?\s*(full|tron doi|\d+\s*(?:ngay|thang|days?|months?|gio|h|d))\b""")
    private val models = setOf("opus","sonnet","haiku","gpt","gemini","claude","deepseek","grok")

    private val quotaMoney = Regex("""(?:\$\s*\d+(?:[.,]\d+)?|\b\d+(?:[.,]\d+)?\s*(?:\$|usd\b))\s*(?:credits?\b|balance\b|(?:/|per\s+|moi\s+)\s*(?:ngay|days?|d|thang|months?|mo|\d+\s*(?:h|gio))\b)""")
    fun saleText(text: String): String {
        val stripped = quotaMoney.replace(text, " ")
        return if (monthlyPrice.matches(text)) text else stripped
    }
    private val monthlyPrice = Regex("""^[^$]*?(?:\$\s*\d+(?:[.,]\d+)?|\d+(?:[.,]\d+)?\s*(?:\$|usd))\s*/\s*(?:thang|months?|mo)\s*$""")
    fun explicitCredit(text: String) = if (monthlyPrice.matches(text)) null else quotaMoney.find(text)?.value

    fun stripUsage(text: String) = usage.replace(text, " ")
    fun stripQuota(text: String) = stripUsage(saleText(text))

    private fun cycle(rest: String) = when (val unit = period.find(rest)?.groupValues?.get(1)) {
        null -> ""
        "ngay","day","days","d" -> "/ngày"
        "thang","month","months","mo" -> "/tháng"
        else -> "/" + unit.replace(" ", "").replace("gio", "h")
    }

    fun details(raw: String, credit: Double?): String {
        val text = Folding.fold(raw)
        val parts = sortedSetOf<String>()
        usage.findAll(text).forEach { m ->
            val (n, scale, kind) = m.destructured
            val size = when (scale) {
                "trieu","million","m" -> "M"
                else -> scale.uppercase()
            }
            val unit = when (kind) {
                "requests","req","request","calls","call","luot" -> "request"
                "credits","cre" -> "credit"
                else -> kind.removeSuffix("s")
            }
            parts += n.replace(',', '.') + size + " " + unit + cycle(text.substring(m.range.last + 1))
        }
        if (credit != null) {
            val suffix = (quotaMoney.find(text)?.let { dollars.find(text, it.range.first) } ?: dollars.find(text))?.let { cycle(text.substring(it.range.last + 1)) }.orEmpty()
            parts += credit.toString().removeSuffix(".0") + "$ credit" + suffix
        }
        val clean = stripUsage(text).replace(Regex("""\b\d+(?:[.,]\d+)?\s*(?:k|vnd|d|tr)\b"""), " ")
        features.findAll(clean).forEach { m ->
            val rest = clean.substring(m.range.last + 1)
            val tag = when (m.value) {
                "bh","bao hanh","warranty" -> "BH " + (guarantee.find(rest)?.groupValues?.get(1)?.replace("ngay", "ngày")?.replace("thang", "tháng") ?: "chưa rõ hạn")
                "no bh","khong bh" -> "không BH"
                "share","shared","dung chung" -> "dùng chung"
                "private","ca nhan","dung rieng" -> "riêng"
                "chinh chu" -> "chính chủ"
                "cap san" -> "cấp sẵn"
                "unlimited","khong gioi han" -> "không giới hạn"
                in models -> {
                    val version = modelVersion.find(rest)?.groupValues?.get(1)
                    if (version == null && m.value in setOf("claude","gemini")) return@forEach
                    m.value + (version?.let { " $it" } ?: "")
                }
                else -> m.value
            }
            parts += tag.trim()
        }
        return parts.joinToString(" · ")
    }
}
