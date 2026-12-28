package com.essage.core.intelligence

import java.util.Locale

/**
 * Banks whose texts Essage reads in full. Only a text from one of these exact [senders] is ever
 * read as a bank's, whatever it says: a look-alike sender must not get a card that looks official.
 */
enum class Bank(vararg senders: String) {
    Saman("9999920000", "9820000", "6219"),
    Mellat("bank mellat", "6104"),
    Pasargad("b.pasargad", "20009000"),
    Melli("700717", "bank melli", "6037", "9830009417"),
    Sepah("sepah bank", "6715000"),
    Saderat("banksaderat", "700719", "98700719", "9830009419"),
    Tejarat("tejaratbank"),
    Maskan("bank maskan", "maskan bank", "maskanbank"),
    Refah("refah bank", "refahbank", "100031", "100032"),
    Blu("9999987641", "90000258", "300087641"),
    Resalat("resalatbank"),
    EghtesadNovin("enbank", "500015", "200050"),
    Khavarmianeh("20004861", "9820004860"),
    ;

    /** As [canonical] writes them. */
    private val senders: Set<String> = senders.toSet()

    companion object {
        /** The bank that texts from [sender], or null. Always the whole sender, never its last digits. */
        fun of(sender: String): Bank? {
            val key = canonical(sender)
            return entries.firstOrNull { key in it.senders }
        }

        /** A name in lower case, or a number's national digits: "+98 70…", "009870…" and "70…" are one sender. */
        private fun canonical(sender: String): String {
            val text = sender.trim()
            if (text.any { it.isLetter() }) return text.replace(SPACES, " ").lowercase(Locale.ROOT)
            val digits = TextNormalizer.toAsciiDigits(text).filter { it in '0'..'9' }
            return when {
                text.startsWith("+98") -> digits.drop(2)
                // Another country's number never matches a local line with the same digits.
                text.startsWith("+") -> "+$digits"
                digits.startsWith("0098") -> digits.drop(4)
                digits.startsWith("98") && digits.length >= MIN_WITH_PREFIX -> digits.drop(2)
                digits.startsWith("0") -> digits.drop(1)
                else -> digits
            }
        }

        private val SPACES = Regex("\\s+")

        /** Shorter than this, a leading 98 is part of the number itself. */
        private const val MIN_WITH_PREFIX = 8
    }
}

/** What a bank's text says. Amounts are in rials, as the banks write them. */
sealed interface BankText {
    val bank: Bank
    val rials: Long
}

/** Money that left or reached one of the user's accounts. */
data class BankMovement(
    override val bank: Bank,
    /** The account as the bank writes it; only for telling two accounts apart. */
    val account: String,
    /** True for a deposit. */
    val incoming: Boolean,
    override val rials: Long,
    /** The balance after it, when the text gives one. */
    val balance: Long?,
    val kind: Kind = Kind.Other,
) : BankText {
    enum class Kind { Purchase, Transfer, Bill, Fee, Interest, Other }

    /** The balance before it, worked out from this one text; never from an older one. */
    val balanceBefore: Long? get() = balance?.let { if (incoming) it - rials else it + rials }
}

/** A one-time code that approves one payment or transfer. */
data class BankCode(
    override val bank: Bank,
    val code: String,
    override val rials: Long,
    /** The shop being paid, as the bank writes it. */
    val payee: String? = null,
    /** The card the money goes to, with every digit the text shows: "621986******4410". See [BankCard]. */
    val card: String? = null,
    /** When the code stops working, as seconds into the day in Iran; only some banks say. */
    val expiresAtSecond: Int? = null,
) : BankText {
    /** How long the code still works at [nowMillis]; null when the text doesn't say, or says something odd. */
    fun millisLeft(nowMillis: Long): Long? {
        val end = expiresAtSecond ?: return null
        val now = Math.floorMod(nowMillis + IRAN_OFFSET_MILLIS, DAY_MILLIS)
        // Just after midnight for a code that ends then.
        val left = Math.floorMod(end * 1_000L - now, DAY_MILLIS)
        // Codes last about two minutes: anything longer is a late text or a phone clock that is off.
        return left.takeIf { it in MIN_LEFT_MILLIS..MAX_LEFT_MILLIS }
    }

    private companion object {
        /** Iran has had no summer time since 2022. */
        const val IRAN_OFFSET_MILLIS = 12_600_000L
        const val DAY_MILLIS = 86_400_000L
        const val MIN_LEFT_MILLIS = 5_000L
        const val MAX_LEFT_MILLIS = 180_000L
    }
}

/**
 * Reads the texts of the banks in [Bank]. Each bank has a handful of fixed layouts; a text in any
 * other (an offer, a login notice, a layout the bank changed) is null and stays an ordinary text.
 */
object BankTexts {
    fun read(sender: String, body: String): BankText? {
        val bank = Bank.of(sender) ?: return null
        // Same length as the body, so a shop's name is cut from the original.
        val text = TextNormalizer.normalize(body).replace('\r', ' ')
        return when (bank) {
            Bank.Saman -> saman(text, body)
            Bank.Mellat -> mellat(text, body)
            Bank.Pasargad -> pasargad(text, body)
            Bank.Melli -> signed(Bank.Melli, text)
            Bank.Sepah -> sepah(text)
            Bank.Saderat -> saderat(text)
            Bank.Tejarat -> tejarat(text, body)
            Bank.Maskan -> maskan(text, body)
            Bank.Refah -> refah(text)
            Bank.Blu -> blu(text)
            Bank.Resalat -> dotted(Bank.Resalat, text)
            Bank.EghtesadNovin -> eghtesadNovin(text)
            Bank.Khavarmianeh -> khavarmianeh(text)
        }
    }

    private fun saman(text: String, body: String): BankText? {
        SAMAN_MOVE.find(text)?.let { m ->
            val what = m.groupValues[3] + if (m.groupValues[3].isBlank()) text.substring(m.range.last + 1) else ""
            return movement(Bank.Saman, m.groupValues[4], m.groupValues[1] == DEPOSIT, m.groupValues[2], m.groupValues[5], kindOf(what, m.groupValues[1] == DEPOSIT))
        }
        val m = SAMAN_CODE.find(text) ?: return null
        val head = text.substring(0, m.range.first)
        val end = m.groups[3]?.let { (m.groupValues[3].toInt() * 60 + m.groupValues[4].toInt()) * 60 + m.groupValues[5].toInt() }
        return BankCode(
            bank = Bank.Saman,
            rials = rials(m.groupValues[1]) ?: return null,
            code = m.groupValues[2],
            payee = lineAfter(SAMAN_SHOP, head, body),
            card = SAMAN_CARD.find(head)?.let { BankCard.of(it.groupValues[1], it.groupValues[2]) },
            expiresAtSecond = end,
        )
    }

    private fun mellat(text: String, body: String): BankText? {
        MELLAT_MOVE.find(text)?.let { m ->
            return movement(Bank.Mellat, m.groupValues[1], m.groupValues[2] == DEPOSIT, m.groupValues[3], m.groupValues[4])
        }
        MELLAT_INTEREST.find(text)?.let { m ->
            return movement(Bank.Mellat, m.groupValues[1], true, m.groupValues[2], null, BankMovement.Kind.Interest)
        }
        return shopCode(Bank.Mellat, MELLAT_CODE, text, body)
    }

    private fun pasargad(text: String, body: String): BankText? {
        dotted(Bank.Pasargad, text)?.let { return it }
        PASARGAD_INTEREST.find(text)?.let { m ->
            return movement(Bank.Pasargad, m.groupValues[1], true, m.groupValues[2], m.groupValues[3], BankMovement.Kind.Interest)
        }
        PASARGAD_FEE.find(text)?.let { m ->
            return movement(Bank.Pasargad, m.groupValues[1], false, m.groupValues[2], m.groupValues[3], BankMovement.Kind.Fee)
        }
        return shopCode(Bank.Pasargad, PASARGAD_CODE, text, body)
    }

    /** Pasargad and Resalat: a dotted account number, the amount with its sign in front, when, the balance. */
    private fun dotted(bank: Bank, text: String): BankMovement? {
        val m = DOTTED_MOVE.find(text) ?: return null
        return movement(bank, m.groupValues[1], m.groupValues[2] == "+", m.groupValues[3], m.groupValues[4])
    }

    /** Melli and Saderat: what it was, the amount with its sign behind, the account, the balance. */
    private fun signed(bank: Bank, text: String): BankMovement? {
        val m = SIGNED_MOVE.find(text) ?: return null
        val incoming = m.groupValues[3] == "+"
        return movement(bank, m.groupValues[4], incoming, m.groupValues[2], m.groupValues[5], kindOf(m.groupValues[1], incoming))
    }

    private fun sepah(text: String): BankText? {
        SEPAH_INTEREST.find(text)?.let { m ->
            return movement(Bank.Sepah, m.groupValues[1], true, m.groupValues[2], m.groupValues[3], BankMovement.Kind.Interest)
        }
        SEPAH_GROUP.find(text)?.let { m ->
            return movement(Bank.Sepah, m.groupValues[1], true, m.groupValues[2], m.groupValues[3])
        }
        val m = SEPAH_MOVE.find(text) ?: return null
        val incoming = incoming(m.groupValues[1]) ?: return null
        val what = m.groupValues[1] + " " + text.substring(m.range.last + 1)
        return movement(Bank.Sepah, m.groupValues[3], incoming, m.groupValues[2], m.groupValues[4], kindOf(what, incoming))
    }

    private fun saderat(text: String): BankText? {
        signed(Bank.Saderat, text)?.let { return it }
        val m = SADERAT_CARD.find(text) ?: return null
        val incoming = incoming(m.groupValues[2]) ?: return null
        return movement(Bank.Saderat, m.groupValues[1], incoming, m.groupValues[3], m.groupValues[4], kindOf(m.groupValues[2], incoming))
    }

    private fun tejarat(text: String, body: String): BankText? {
        TEJARAT_CARD.find(text)?.let { m ->
            val incoming = incoming(m.groupValues[2]) ?: return null
            return movement(Bank.Tejarat, m.groupValues[1].filter(Char::isDigit), incoming, m.groupValues[3], m.groupValues[4], kindOf(m.groupValues[2], incoming))
        }
        TEJARAT_ACCOUNT.find(text)?.let { m ->
            val incoming = m.groupValues[2] == DEPOSIT
            return movement(Bank.Tejarat, m.groupValues[1], incoming, m.groupValues[3], m.groupValues[5], kindOf(m.groupValues[4], incoming))
        }
        return shopCode(Bank.Tejarat, SHOP_CODE, text, body) ?: transferCode(Bank.Tejarat, text)
    }

    private fun maskan(text: String, body: String): BankText? {
        MASKAN_MOVE.find(text)?.let { m ->
            val incoming = m.groupValues[2] == "+"
            return movement(Bank.Maskan, m.groupValues[4], incoming, m.groupValues[3], m.groupValues[5], kindOf(m.groupValues[1], incoming))
        }
        return shopCode(Bank.Maskan, SHOP_CODE, text, body) ?: transferCode(Bank.Maskan, text)
    }

    private fun refah(text: String): BankText? {
        REFAH_MOVE.find(text)?.let { m ->
            return movement(Bank.Refah, "", m.groupValues[1] == DEPOSIT, m.groupValues[2], m.groupValues[3])
        }
        val m = REFAH_SIGNED.find(text) ?: return null
        // The sign stands on either side of the amount, but never on both or neither.
        val incoming = when (m.groupValues[3] + m.groupValues[5]) {
            "+" -> true
            "-" -> false
            else -> return null
        }
        return movement(Bank.Refah, m.groupValues[1], incoming, m.groupValues[4], m.groupValues[6], kindOf(m.groupValues[2], incoming))
    }

    private fun blu(text: String): BankText? {
        val m = BLU_MOVE.find(text) ?: return null
        val incoming = m.groupValues[2] == "به"
        // Only the title: the line of the amount starts with the user's name.
        val title = text.substring(0, m.range.first).substringBeforeLast('\n', "")
        return movement(Bank.Blu, "", incoming, m.groupValues[1], m.groupValues[3], kindOf(title, incoming))
    }

    private fun eghtesadNovin(text: String): BankText? {
        val m = EN_MOVE.find(text) ?: return null
        return movement(Bank.EghtesadNovin, m.groupValues[2], m.groupValues[1] == DEPOSIT, m.groupValues[3], m.groupValues[4])
    }

    /** The amount stands alone on a line; what it was is before or after it, and the balance may be starred out. */
    private fun khavarmianeh(text: String): BankText? {
        val m = KHAVAR_AMOUNT.find(text) ?: return null
        val balance = KHAVAR_BALANCE.find(text) ?: return null
        val incoming = m.groupValues[1] == "+"
        return movement(Bank.Khavarmianeh, "", incoming, m.groupValues[2], balance.groupValues[1].ifEmpty { null }, kindOf(text, incoming))
    }

    /** Three groups: the shop's name, the amount, the code. */
    private fun shopCode(bank: Bank, layout: Regex, text: String, body: String): BankCode? {
        val m = layout.find(text) ?: return null
        val name = m.groups[1]!!.range
        return BankCode(
            bank = bank,
            rials = rials(m.groupValues[2]) ?: return null,
            code = m.groupValues[3],
            payee = clean(body.substring(name.first, name.last + 1)),
        )
    }

    /** A code for a card-to-card or other transfer; four groups: the card's first and last digits, the amount, the code. */
    private fun transferCode(bank: Bank, text: String): BankCode? {
        val m = TRANSFER_CODE.find(text) ?: return null
        return BankCode(
            bank = bank,
            card = m.groupValues[2].ifEmpty { null }?.let { BankCard.of(m.groupValues[1], it) },
            rials = rials(m.groupValues[3]) ?: return null,
            code = m.groupValues[4],
        )
    }

    private fun movement(
        bank: Bank,
        account: String,
        incoming: Boolean,
        amount: String,
        balance: String?,
        kind: BankMovement.Kind = BankMovement.Kind.Other,
    ): BankMovement? {
        return BankMovement(
            bank = bank,
            account = account,
            incoming = incoming,
            rials = rials(amount)?.takeIf { it > 0 } ?: return null,
            balance = balance?.let(::rials),
            kind = kind,
        )
    }

    /** Which way money went, for layouts that only say so in words; null when the words don't settle it. */
    private fun incoming(what: String): Boolean? = when {
        DEPOSIT in what || "برگشت" in what -> true
        OUTGOING.any { it in what } -> false
        else -> null
    }

    private fun kindOf(what: String, incoming: Boolean): BankMovement.Kind = when {
        "کارمزد" in what -> BankMovement.Kind.Fee
        // Money coming back from a shop is no purchase. "پایانه" is a shop's card reader, "پایا" a transfer.
        "خرید" in what || "پایانه" in what -> if (incoming) BankMovement.Kind.Other else BankMovement.Kind.Purchase
        "قبض" in what || "قبوض" in what -> BankMovement.Kind.Bill
        "سود" in what -> BankMovement.Kind.Interest
        "انتقال" in what || "کارت به کارت" in what || "پایا" in what || "ساتنا" in what -> BankMovement.Kind.Transfer
        else -> BankMovement.Kind.Other
    }

    private fun lineAfter(marker: Regex, head: String, body: String): String? {
        val line = marker.find(head)?.groups?.get(1) ?: return null
        return clean(body.substring(line.range.first, line.range.last + 1))
    }

    /** A name on one line, without the invisible marks banks put around text. */
    private fun clean(name: String): String? =
        name.filterNot { it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' || it == '\u200E' || it == '\u200F' }
            .trim()
            .take(MAX_NAME)
            .ifEmpty { null }

    private fun rials(number: String): Long? = number.replace(",", "").toLongOrNull()

    private const val DEPOSIT = "واریز"
    private val OUTGOING = listOf("برداشت", "خرید", "قبض", "قبوض", "کارمزد", "انتقال به")
    private const val MAX_NAME = 60
    private const val N = "(\\d[\\d,]*)"
    private const val BALANCE = "(-?\\d[\\d,]*)"

    /** The end of a line, with any empty lines after it. */
    private const val END = " *\\n[ \\n]*"
    private const val START = "(?:^|\\n) *"
    private const val RIAL = "(?: *ریال)?"

    private val SAMAN_MOVE = Regex("(برداشت|واریز) مبلغ *$N *(?:ریال)? *([^\\n]*)\\n *(?:از|به) +([\\d-]+) *\\n *مانده *$BALANCE")
    private val SAMAN_CODE = Regex("مبلغ *$N *ریال *\\n *رمز *(\\d{4,8})\\b(?: *\\n *زمان اعتبار رمز *(\\d{1,2}):(\\d{2}):(\\d{2}))?")
    private val SAMAN_SHOP = Regex("\\n *خرید *\\n([^\\n]+)\\n")
    private val SAMAN_CARD = Regex("\\n *انتقال به *\\n *(\\d{4,6})\\*+(\\d{4})\\b")

    private val MELLAT_MOVE = Regex("حساب *(\\d+)$END(برداشت|واریز) *$N${END}مانده *$BALANCE")
    private val MELLAT_INTEREST = Regex("واریز سود[^\\n]*${END}حساب *(\\d+)${END}مبلغ *$N")
    private val MELLAT_CODE = Regex("خرید از *\\n([^\\n]+)\\n *مبلغ *$N *\\n *رمز پویا *(\\d{4,8})\\b")

    private val DOTTED_MOVE = Regex("(\\d[\\d.]{5,}) *\\n *([+-])$N *\\n[^\\n]*\\n *مانده: *$BALANCE")
    private val PASARGAD_INTEREST = Regex("واریز سود به: *([\\d.]+) *\\n *مبلغ: *$N[^\\n]*\\n[^\\n]*\\n *موجودی: *$BALANCE")
    private val PASARGAD_FEE = Regex("کارمزد[^\\n]*\\s+برداشت از: *([\\d.]+)\\s+مبلغ: *$N *ریال\\s+[\\d/_:-]+\\s+موجودی: *$BALANCE")
    private val PASARGAD_CODE = Regex("\\n *خرید *\\n([^\\n]+)\\n *مبلغ: *$N *\\n *رمز: *(\\d{4,8})\\b")

    private val SIGNED_MOVE = Regex("$START([^\\n:]+): *$N([+-])\\s+حساب: *(\\d+)\\s+مانده: *$BALANCE")

    private val SEPAH_INTEREST = Regex("واریز سود به: *(\\d+) *\\n *مبلغ: *$N[^\\n]*\\n[^\\n]*\\n *مانده: *$BALANCE")
    private val SEPAH_GROUP = Regex("پرداخت گروهی${END}حساب *: *(\\d+)${END}مبلغ: *$N$RIAL${END}مانده: *$BALANCE[^\\n]*\\n[^\\n]*\\n *واریز")
    private val SEPAH_MOVE = Regex("$START([^\\n:]+): *$N[^\\n]*\\n *حساب *: *(\\d+) *\\n *مانده: *$BALANCE[^\\n]*")

    private val SADERAT_CARD = Regex("کارت: *(\\d{4,})$END([^\\n:]+): *$N$RIAL${END}مانده: *$BALANCE")

    private val TEJARAT_CARD = Regex("کارت: *(\\d[\\d*]+)${END}نوع تراکنش: *([^\\n]+)${END}مبلغ: *$N$RIAL${END}مانده: *$BALANCE")
    private val TEJARAT_ACCOUNT = Regex("حساب: *(\\d+)$END(برداشت|واریز): *$N$RIAL$END(?:از طریق: *([^\\n]*)$END)?مانده: *$BALANCE")

    private val MASKAN_MOVE = Regex("$START([^\\n:]+): *([+-])$N$RIAL$END(?:حساب: *(\\d+)$END)?مانده: *$BALANCE")

    private val REFAH_MOVE = Regex("(واریز|برداشت) مبلغ *$N$RIAL${END}مانده *$BALANCE")
    private val REFAH_SIGNED = Regex("حساب *(\\d+)$END([^\\n\\d+-]*)([+-]?)$N([+-]?)${END}مانده *$BALANCE")

    private val BLU_MOVE = Regex("$N *ریال (به|از) حساب شما (?:نشست|پرید)[^\\n]*${END}موجودی: *$BALANCE")

    private val EN_MOVE = Regex("(برداشت|واریز): *(\\d[\\d-]+)$END[+-]?$N$RIAL${END}مانده: *$BALANCE")

    private val KHAVAR_AMOUNT = Regex("\\n *([+-])$N *(?=\\n)")
    private val KHAVAR_BALANCE = Regex("\\n *مانده *(?:$BALANCE|\\*+)")

    /** Tejarat and Maskan: groups as [shopCode] needs them. */
    private val SHOP_CODE = Regex("${START}خرید$END([^\\n]+)${END}مبلغ:? *$N$RIAL${END}رمز:? *(\\d{4,8})\\b")
    private val TRANSFER_CODE = Regex("${START}انتقال(?: به)?$END(?:(\\d{6})\\*?(\\d{4})$END)?مبلغ:? *$N$RIAL${END}رمز:? *(\\d{4,8})\\b")
}

/** A card number as a bank shows it, with stars for what it hides. */
object BankCard {
    private const val LENGTH = 16
    const val SHOWN_LAST = 4

    fun of(first: String, last: String): String = first + "*".repeat((LENGTH - first.length - last.length).coerceAtLeast(0)) + last

    /** "6219 86•• •••• 4410"; what was kept with only its last digits stays "•• 4410". */
    fun written(card: String): String =
        if (card.length <= SHOWN_LAST) "•• $card" else card.replace('*', '•').chunked(4).joinToString(" ")

    /** Whether two texts can mean one card: one of them may show fewer digits. */
    fun same(a: String, b: String): Boolean = when {
        a.length == b.length -> a == b
        else -> (a.length <= SHOWN_LAST || b.length <= SHOWN_LAST) && a.takeLast(SHOWN_LAST) == b.takeLast(SHOWN_LAST)
    }
}

/** How two bank texts belong together. Pure; [BankText] and when each arrived are all it needs. */
object BankLinks {
    /** A bank's text with its place in the message store. */
    data class Dated<T : BankText>(val value: T, val atMillis: Long, val messageId: Long, val address: String)

    /** The code that approved [paid]: the latest one from the same bank, for the same amount, shortly before. */
    fun codeFor(paid: Dated<BankMovement>, codes: List<Dated<BankCode>>): Dated<BankCode>? {
        if (paid.value.incoming || paid.value.kind == BankMovement.Kind.Fee) return null
        return codes
            .filter { it.value.bank == paid.value.bank && it.value.rials == paid.value.rials }
            .filter { paid.atMillis - it.atMillis in -CLOCK_SLACK_MILLIS..CODE_WINDOW_MILLIS }
            .maxByOrNull { it.atMillis }
    }

    /**
     * The other half of a move between the user's own accounts: the same amount in the other
     * direction, on another account, within a minute.
     */
    fun otherSide(one: Dated<BankMovement>, others: List<Dated<BankMovement>>): Dated<BankMovement>? = others
        .filter { it.messageId != one.messageId && it.value.incoming != one.value.incoming && it.value.rials == one.value.rials }
        .filter { it.value.bank != one.value.bank || it.value.account != one.value.account }
        .filter { kotlin.math.abs(it.atMillis - one.atMillis) <= MOVE_WINDOW_MILLIS }
        .minByOrNull { kotlin.math.abs(it.atMillis - one.atMillis) }

    /** How far back a text can still belong with one that arrives now. */
    const val CODE_WINDOW_MILLIS = 10 * 60_000L
    private const val MOVE_WINDOW_MILLIS = 60_000L

    /** Two texts sent seconds apart can arrive in the wrong order. */
    private const val CLOCK_SLACK_MILLIS = 5_000L
}
