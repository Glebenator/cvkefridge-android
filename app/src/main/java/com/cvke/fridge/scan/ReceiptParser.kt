// Extract grocery names and supported purchase amounts from the lines of one receipt.
package com.cvke.fridge.scan

import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.inventory.Names
import com.cvke.fridge.inventory.QuantityText
import com.cvke.fridge.inventory.TypedQuantity

internal data class ReceiptItem(
    val name: String,
    val quantity: Long = 1000,
    val unit: MeasureUnit = MeasureUnit.PCS,
    val checkQuantity: Boolean = false,
)

internal object ReceiptParser {
    private const val MONEY = """\d{0,4}[.,]\d{2}"""
    private const val PRICE = """\$?\s*$MONEY"""
    private const val MASS = """(?:kg|g|lbs?|oz)"""
    private const val RATE = """(?:@|x|×)\s*$PRICE(?:\s*(?:/|per\s+)\s*$MASS)?"""
    private val cost = Regex("""(?:^|\s|(?=\$))($PRICE)\s*(?:[ftnhabgx]{1,2}|cad|usd)?$""", RegexOption.IGNORE_CASE)
    private val weight = Regex(
        """(?:^|\s)(\d{1,4}(?:[.,]\d{1,3})?|[.,]\d{1,3})\s*($MASS)\b\s*($RATE)?(?:\s+($PRICE))?$""",
        RegexOption.IGNORE_CASE,
    )
    private val rate = Regex("""$RATE(?:\s+$PRICE)?""", RegexOption.IGNORE_CASE)
    private val weightStart = Regex("""^(?:\d|[.,]\d)[\d.,]*\s*$MASS\b""", RegexOption.IGNORE_CASE)
    private val countFirst = Regex("""^(?:qty\s*:?\s*(\d{1,2})\s+|(\d{1,2})\s*[x×]\s*(?=\p{L}))""", RegexOption.IGNORE_CASE)
    private val countLast = Regex("""\s+(?:qty\s*:?\s*(\d{1,2})|(\d{1,2})\s*[@x×]\s*($PRICE))$""", RegexOption.IGNORE_CASE)
    private val costBreakdown = Regex("""\d{1,2}\s*[@x×]\s*$PRICE\s+$PRICE""", RegexOption.IGNORE_CASE)
    private val offer = Regex("""\s+\d{1,2}\s*(?:for|/)\s*$PRICE$""", RegexOption.IGNORE_CASE)
    private val taxFlag = Regex("""\s+[FTNH]$""")
    private val code = Regex("""^(?:(?:plu|sku|upc)\s*#?\s*)?\d{4,14}\s+""", RegexOption.IGNORE_CASE)
    private val pack = Regex(
        """\b(?:\d{1,2}\s*[x×]\s*)?\d{1,4}(?:[.,]\d{1,2})?\s*(?:fl\s*oz|$MASS|ml|l|gal|qt|pt|ct|pk|pcs?|packs?)\b|\b\d{1,3}(?:[.,]\d)?%""",
        RegexOption.IGNORE_CASE,
    )
    private val word = Regex("""\p{L}{2,}""")
    private val wordComma = Regex("""(?<=[\p{L}\p{M}])\s*,\s*(?=\p{L})""")
    private val nameCharacters = Regex("""[\p{L}\p{M} '&’+.-]+""")
    private val end = Regex(
        """^(?:(?:(?:sub|grand|net)[ -]*)?t\s*o\s*t\s*a\s*l|balance\s+due|amount\s+due|tender(?:ed)?|thank\s+you)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val reversal = Regex("""^(?:void(?:ed)?|refund|return)\s+""", RegexOption.IGNORE_CASE)
    private val adjustment = Regex("""\s+[-−]?\s*($PRICE)[-−]?\s*[a-z]?$""", RegexOption.IGNORE_CASE)
    private val bagTypes = setOf("plastic", "shopping", "paper", "reusable", "carryout", "grocery")
    private val headings = setOf(
        "item", "items", "product", "products", "name", "names", "description", "descriptions", "quantity", "qty",
        "unit", "units", "price", "prices", "amount", "amounts", "code", "codes",
    )
    private val excluded = setOf(
        "subtotal", "balance", "due", "tax", "taxes", "gst", "hst", "pst", "qst", "vat", "tip", "gratuity", "service",
        "revenue", "report", "gross", "collected", "cashout", "sales", "tendered", "charge", "charges", "transaction",
        "cash", "cashback", "tender", "change", "credit", "debit", "card", "visa", "mastercard", "master", "amex", "discover",
        "ebt", "wic", "foodstamps", "stamps", "eft", "eftpos", "prepaid", "paypal", "pay", "cheque", "mc", "checking", "chequing",
        "interac", "payment", "paid", "approved", "declined", "auth", "authorization", "account", "acct", "ending", "pin", "aid",
        "trace", "terminal", "trans", "reference", "ref", "loyalty", "points", "member", "membership", "rewards", "reward", "redeemed",
        "coupon", "coupons", "discount", "discounts", "promo", "promotion", "savings", "saved", "save", "off", "offer", "for", "buy",
        "was", "regularly", "earned", "earn", "dues", "plan", "renewal", "redeem", "voucher", "rebate", "tendering",
        "refund", "void", "return", "sale", "deposit", "deposits", "dep", "fee", "fees", "levy", "recycling",
        "store", "market", "grocer", "grocery", "groceries", "supermarket", "receipt", "invoice", "register", "till", "cashier", "clerk",
        "customer", "restaurant", "cafe", "server", "table", "order", "guest", "guests", "check", "tel", "phone", "www", "com",
        "date", "time", "purchase", "items", "number", "price", "amount", "qty", "weight", "each", "per", "code", "barcode",
    )

    fun read(input: List<String>, checkActive: () -> Unit = {}): List<ReceiptItem> {
        val lines = input.mapNotNull {
            checkActive()
            if (it.length > 192) "" else Names.clean(it).takeIf(String::isNotEmpty)
        }
        val items = ArrayList<ReceiptItem>()
        val reversals = HashSet<Int>()
        val unpriced = ArrayList<String>()
        var index = 0
        while (index < lines.size) {
            checkActive()
            val raw = lines[index++]
            if (end.containsMatchIn(raw)) break
            val cancelled = reversal.containsMatchIn(raw)
            val line = if (cancelled) raw.replaceFirst(reversal, "").replace(adjustment) { " " + it.groupValues[1] } else raw
            val price = cost.find(line)
            val inline = weight.find(line)?.takeIf { it.groupValues[3].isNotEmpty() }
            val label = when {
                inline != null -> line.take(inline.range.first)
                price != null -> line.take(price.range.first)
                else -> line
            }.trim().replaceFirst(code, "")
            if (label.isBlank() || !word.containsMatchIn(label)) {
                unpriced.clear()
                continue
            }
            val next = lines.getOrNull(index)
            val below = next?.let(weight::matchEntire)
            val measure = inline ?: below
            if (below != null) index++
            val name = if (below == null) label else label.replace(taxFlag, "")
            val following = lines.getOrNull(index)
            val priceBelow = following?.let(cost::matchEntire) != null
            val rateBelow = measure != null && following?.let(rate::matches) == true
            if (cancelled) {
                unpriced.clear()
                val removed = item(name, price?.groupValues?.get(1), measure) ?: continue
                reversals.add(items.size)
                items.add(removed)
                continue
            }
            if (price == null && measure == null && priceBelow) {
                unpriced.add(label)
                val start = index
                while (index < lines.size && cost.matches(lines[index])) index++
                val prices = index - start
                val labels = if (prices == unpriced.size) unpriced else unpriced.takeLast(1)
                val possibleWeight = lines.getOrNull(index)?.let(weightStart::containsMatchIn) == true
                for ((at, text) in labels.withIndex()) {
                    val candidate = item(text, null, null) ?: continue
                    items.add(if (possibleWeight && at == labels.lastIndex) candidate.copy(checkQuantity = true) else candidate)
                }
                unpriced.clear()
                continue
            }
            if (rateBelow || (measure != null && priceBelow)) index++
            val priced = measure?.groupValues?.get(4)?.isNotEmpty() == true ||
                measure?.groupValues?.get(3)?.isNotEmpty() == true || rateBelow
            if (price == null && !priceBelow && !priced) {
                if (lines.getOrNull(index - 2)?.let(costBreakdown::matches) == true) {
                    item(label, null, null)?.copy(checkQuantity = true)?.let(items::add)
                } else if (isItemName(label)) unpriced.add(label) else unpriced.clear()
                continue
            }
            unpriced.clear()
            val item = item(name, price?.groupValues?.get(1), measure) ?: continue
            val damagedWeight = measure == null && next?.let(weightStart::containsMatchIn) == true
            items.add(if (damagedWeight) item.copy(checkQuantity = true) else item)
        }
        if (reversals.isEmpty()) return items
        val pending = HashMap<ReceiptItem, Int>()
        val kept = ArrayList<ReceiptItem>()
        for (at in items.indices.reversed()) {
            checkActive()
            val item = items[at]
            val key = item.copy(name = item.name.lowercase())
            val count = pending[key] ?: 0
            when {
                at in reversals -> pending[key] = count + 1
                count > 0 -> pending[key] = count - 1
                else -> kept.add(item)
            }
        }
        kept.reverse()
        return kept
    }

    private fun item(label: String, total: String?, measure: MatchResult?): ReceiptItem? {
        val prefix = countFirst.find(label)
        val afterCount = label.removeRangeIfPresent(prefix)
        val suffix = countLast.find(afterCount)
        val multiBuy = offer.find(afterCount)
        val text = afterCount.removeRangeIfPresent(suffix ?: multiBuy).trim()
        if (!isItemName(text)) return null
        val name = if (text.any(Char::isLowerCase)) text else text.split(' ').mapIndexed { index, part ->
            when {
                part.any(Char::isDigit) -> part
                index == 0 -> part.lowercase().replaceFirstChar(Char::titlecase)
                else -> part.lowercase()
            }
        }.joinToString(" ")
        if (measure != null) {
            if (prefix != null || suffix != null || multiBuy != null) return ReceiptItem(name, checkQuantity = true)
            val unit = when (measure.groupValues[2].lowercase()) {
                "kg" -> MeasureUnit.KG
                "g" -> MeasureUnit.G
                else -> return ReceiptItem(name, checkQuantity = true)
            }
            val amount = QuantityText.parse(measure.groupValues[1]) as? TypedQuantity.Value
                ?: return ReceiptItem(name, checkQuantity = true)
            return ReceiptItem(name, amount.thousandths, unit)
        }
        if (multiBuy != null) return ReceiptItem(name, checkQuantity = true)
        val count = prefix ?: suffix ?: return ReceiptItem(name)
        val number = count.groupValues.drop(1).firstNotNullOfOrNull { it.toIntOrNull() }
        val each = suffix?.groupValues?.get(3).orEmpty()
        if (number == null || number < 1 || (prefix != null && suffix != null) ||
            (each.isNotEmpty() && (total == null || cents(each) * number != cents(total)))
        ) return ReceiptItem(name, checkQuantity = true)
        return ReceiptItem(name, number * 1000L)
    }

    private fun String.removeRangeIfPresent(match: MatchResult?) = if (match == null) this else removeRange(match.range)

    private fun cents(text: String) = text.filter(Char::isDigit).toInt()

    fun isItemName(name: String): Boolean {
        if (name.length !in 2..Names.MAX_FOOD_LENGTH) return false
        val label = name.replace(pack, " ").trim()
        val words = if (',' in label) label.replace(wordComma, " ") else label
        if (!nameCharacters.matches(words) || !word.containsMatchIn(words)) return false
        if (words.first() == '-' || words.last() == '-' || words.contains("..")) return false
        val terms = Names.words(words)
        if (terms.all(headings::contains)) return false
        if (terms.firstOrNull() == "total" || terms.lastOrNull() == "total") return false
        if ("snap" in terms && "peas" !in terms && "pea" !in terms) return false
        if (("bag" in terms || "bags" in terms) && (terms.size == 1 || terms.any(bagTypes::contains))) return false
        return terms.none(excluded::contains)
    }
}
