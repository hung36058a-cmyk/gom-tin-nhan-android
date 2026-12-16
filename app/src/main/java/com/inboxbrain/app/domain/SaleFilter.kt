package com.inboxbrain.app.domain

import com.inboxbrain.app.core.Folding

/** A shop name alone is never evidence that the current message is a listing. */
object SaleFilter {
    data class Sale(val kind: String, val offers: List<ParsedShopOffer>)
    private val buyer = Regex("""\b(?:can mua|tim mua|muon mua|co ai ban|ai co ban|ai ban|can tim|xin gia|hoi gia|bao nhieu|gia sao|gia may|con khong|con ko|con k|con hang (?:ko|khong|k|khong a|khong vay)|cho minh|lay giup|minh lay|minh mua|da mua|vua mua|mua roi|looking for|want to buy|wtb|how much|is it available)\b|徵求|求購|想買|請問|還有嗎|多少錢""")
    private val personal = Regex("""\b(?:hang xom|hang dong|ve nha|ve kho lay|nhan lam lop|nhan lam truong|tai lieu hoc|chuyen khoan|chuyen tien|gui tien|gui minh|gui toi|tien phong|da thanh toan|otp|ma xac minh|ma dang nhap|ma xac thuc|so du|giao dich thanh cong|da chuyen|chuyen cho|tra no|muon tien|tien (?:dien|nuoc|nha|an|hoc)|don hang (?:cua|da|dang)|ma don hang|ma van don|dat hang thanh cong|thanh toan thanh cong|da nhan tien|purchase complete|payment received|verification code|login code|tuyen dung|tuyen nhan vien|khong ban|ngung ban)\b|驗證碼|已轉帳|訂單編號""")
    private val seller = Regex("""\b(?:rao ban|shop ban|gia ban|bang gia|thanh ly|pass lai|can pass|nhuong lai|can nhuong|xa kho|nhan (?:dat hang|order|sua chua|thiet ke|in an|don hang|lam video)|cho thue|dat mua|mua ngay|chot don|inbox gia|lien he mua|for sale|selling|order now|buy now|wts)\b|出售|販售|轉讓|出清|特價|預購""")
    private val stock = Regex("""\b(?:hang ve|ve hang|nhap hang|nhap them hang|ve kho|con hang|san hang|ton kho|het hang|het kho|tam het|da ban het|restock(?:ed)?|in stock|out of stock|sold out|back in stock)\b|到貨|售罄|現貨|缺貨""")
    private val promo = Regex("""\b(?:khuyen mai|khuyen mai dac biet|giam gia|giam con|uu dai|flash sale|sale off|discount|ma giam gia|freeship)\b|\b(?:giam|sale)\s*\d+\s*%|優惠|折扣|促銷""")
    private val shop = Regex("""\b(?:shop|store|market|cho|rao vat|mua ban|bot|sieu thi|hang si|sale|gia re|kho)\b|買賣|商城""")
    private val money = Regex("""(?:nt\$|\$|twd\s*)\s*\d+(?:[.,]\d+)?|\b\d+(?:[.,]\d+)*\s*(?:tr\d{0,2}|trieu|k|vnd|dong|d|usdt?|twd)\b|\d\s*元""")
    private val otherCurrency = Regex("""nt\s*\$|\btwd\b|\d\s*元|台幣|臺幣""")
    private val label = Regex("""(?:\bgia\b|\bprice\b|[:：]|[-–—] )\s*(?:nt\$|\$)?\s*\d""")
    private val bareSeller = Regex("""(?:^|\n)\s*(?:(?:mình|em|shop|cần|đang|tôi|anh|tớ|nhà em) +)?(?:bán|pass|nhượng)\s+[\p{L}\d]""", RegexOption.IGNORE_CASE)
    private val start = Regex("""(?i)^[^\p{L}\d]*(?:(?:mình|em|shop|cần|đang|rao) +)?(?:bán|thanh lý|pass(?: lại)?|nhượng lại|for sale|selling|出售)\s*[:：\-]?\s*""")
    private val trailing = Regex("""(?i)\s+(?:giá(?: bán)?|còn hàng|hết hàng|vừa về|mới về|restock|sold out|in stock|out of stock|inbox|liên hệ)\b.*$""")
    fun priceAtStart(value: String) = money.find(Folding.fold(value.trim()).replace('₫', 'd'))?.range?.first == 0

    fun classify(pkg: String, title: String, body: String, outgoing: Boolean = false, collapsed: Boolean = false): Sale? {
        if (outgoing || collapsed || !ShopPriceParser.isShopSource(pkg) || body.isBlank()) return null
        val clean = ShopLinks.withoutUrls(body).trim()
        val f = Folding.fold(clean).replace('₫', 'd')
        if (personal.containsMatchIn(f) || buyer.containsMatchIn(f)) return null
        val selling = seller.containsMatchIn(f) || bareSeller.containsMatchIn(clean) ||
            Regex("""\bbán (?:gấp|sỉ|lẻ)\b|^(?:dịch vụ|nhận sửa|nhận làm|cung cấp dịch vụ) """, RegexOption.IGNORE_CASE).containsMatchIn(clean) ||
            Regex("""^(?:can ban|minh ban|em ban) [a-z0-9 ]+$""").matches(clean.lowercase())
        if (('?' in f || '？' in f) && (!selling || !f.contains('\n'))) return null
        val sold = ShopPriceParser.reportsSoldOut(f) || "售罄" in f || "缺貨" in f || "da ban het" in f
        val priced = money.containsMatchIn(f)
        val catalog = ShopPriceParser.hasProduct(clean)
        val shopTitle = shop.containsMatchIn(Folding.fold(title))
        val inventory = sold || stock.containsMatchIn(f) ||
            Regex("""\b(?:hang moi ve|hang vua ve|moi ve hang|vua ve hang|moi ve lo|vua ve lo)\b""").containsMatchIn(f) ||
            (Regex("""\b(?:moi ve|vua ve|co san)\b""").containsMatchIn(f) && (catalog || priced))
        val promotion = promo.containsMatchIn(f)
        if (Regex("""^(?:minh|em|anh|chi|ban be|tien|tong|no|phi|chuyen|tra)[:：]\s*\d""").containsMatchIn(f)) return null
        val listed = priced && (catalog || shopTitle || label.containsMatchIn(f) ||
            Regex("""^[^\d\n]{2,48}\s+\d+(?:[.,]\d+)?(?:k|tr|trieu|vnd|d)\s*$""").matches(f) &&
                Regex("""\b(?:ao|quan|vay|giay|dep|tui|ban hoc|ghe|xe|dien thoai|iphone|laptop|may tinh|tai nghe|sach|banh|ca phe|tra sua|noi com|camera)\b""").containsMatchIn(f))
        if (!(selling || promotion || inventory || listed)) return null
        val quotes = when {
            otherCurrency.containsMatchIn(f) -> emptyList()
            catalog -> ShopPriceParser.parseOffers(body, "", knownOnly = true)
            else -> generic(clean, sold)
        }
        if (quotes.isEmpty() && !selling && !inventory && !promotion && !otherCurrency.containsMatchIn(f)) return null
        return Sale(when {
            sold -> "Hết hàng"
            promotion -> "Khuyến mãi"
            inventory -> "Cập nhật kho"
            else -> "Rao bán"
        }, quotes)
    }

    private fun generic(text: String, sold: Boolean): List<ParsedShopOffer> {
        val lines = text.lines().map { it.trim() }.filter(String::isNotEmpty)
        return lines.mapIndexedNotNull { i, line ->
            val f = Folding.fold(line).replace('₫', 'd')
            val price = money.findAll(f).singleOrNull()
            if (Regex("""^(?:ship|phi ship|tien ship|phi van chuyen|dat coc|coc|giam|tiet kiem)\b""").containsMatchIn(f))
                return@mapIndexedNotNull null
            if (price == null && (!sold || lines.size != 1)) return@mapIndexedNotNull null
            var name = line.take(price?.range?.first ?: line.length).replace(start, "")
                .replace(trailing, "").trim(' ', ':', '：', '-', '–', '—', '|')
            if (name.isBlank() || Folding.fold(name) in setOf("gia", "gia ban", "price"))
                name = lines.getOrNull(i - 1)?.replace(start, "")?.trim().orEmpty()
            if (name.count(Char::isLetter) < 2 || name.length > 90) return@mapIndexedNotNull null
            val key = "item:" + Folding.fold(name).replace(Regex("""\s+"""), " ")
            val quote = price?.let { ShopPriceParser.parseOffers("Mặt hàng: " + it.value).singleOrNull() }
            if (quote == null && !sold) return@mapIndexedNotNull null
            val amount = quote?.priceVnd ?: 0L
            val display = quote?.priceDisplay ?: "Không báo giá"
            ParsedShopOffer(name, key, "", amount, display, 1.0, "mặt hàng", amount, display,
                if (sold && lines.size == 1 || ShopPriceParser.reportsSoldOut(f)) "Hết hàng" else "", null, line.take(240))
        }
    }

    fun quality(raw: String): String {
        val f = Folding.fold(raw)
        val features = listOfNotNull(
            when {
                Regex("""\b(?:dung chung|shared|share|ghep)\b""").containsMatchIn(f) -> "Dùng chung"
                Regex("""\b(?:ca nhan|private|dung rieng)\b""").containsMatchIn(f) -> "Dùng riêng"
                else -> null
            },
            when {
                Regex("""\b(?:khong bh|khong bao hanh|no warranty)\b""").containsMatchIn(f) -> "Không bảo hành"
                else -> Regex("""\b(?:bh|bao hanh|warranty)\s*[:\-]?\s*(\d+)\s*(ngay|thang|nam|days?|months?)\b""")
                    .find(f)?.let { "Bảo hành " + it.groupValues[1] + " " + when (it.groupValues[2]) {
                        "ngay", "day", "days" -> "ngày"
                        "nam" -> "năm"
                        else -> "tháng"
                    } }
            },
            if (Regex("""\b(?:da su dung|hang cu|second hand|used)\b""").containsMatchIn(f)) "Đã sử dụng" else null
        )
        return features.joinToString(" · ").ifBlank { "Chưa rõ điều kiện và bảo hành" }
    }
}
