package com.essage.app.brands

import java.io.File
import java.util.Locale
import org.json.JSONException
import org.json.JSONObject

/** Puts every way one sender is written into one spelling, so the list only holds each once. */
object BrandSender {
    /**
     * A name is trimmed and lowercased. A number comes down to its national digits, so "+98 7000…",
     * "00987000…" and "7000…" are one sender. A number from abroad keeps its "+", so it never
     * matches a local line with the same digits. Always the whole sender, never its last digits.
     */
    fun canonical(address: String): String {
        val text = address.trim()
        if (text.any { it.isLetter() }) return text.replace(SPACES, " ").lowercase(Locale.ROOT)
        val all = buildString { for (c in text) if (c.isDigit()) append(c.digitToInt()) }
        val plus = text.startsWith("+")
        val abroad = plus || all.startsWith("00")
        val digits = if (plus) all else all.removePrefix("00")
        return when {
            digits.startsWith(IRAN) && digits.length >= MIN_WITH_PREFIX -> digits.drop(IRAN.length)
            abroad -> "+$digits"
            digits.startsWith("0") && digits.length >= MIN_WITH_PREFIX -> digits.drop(1)
            else -> digits
        }
    }

    private val SPACES = Regex("\\s+")
    private const val IRAN = "98"

    /** Shorter than this, a leading 98 or 0 is part of a short code. */
    private const val MIN_WITH_PREFIX = 6
}

/** One business of the list, with its name in both of the app's languages. */
data class ListedBrand(
    val id: String,
    val en: String,
    val fa: String,
    val senders: List<String>,
    val lightArgb: Int,
    val darkArgb: Int,
    val logo: File?,
)

/** The downloaded list: which business each sender is. */
class BrandPack(val brands: List<ListedBrand>) {
    private val bySender: Map<String, ListedBrand> = HashMap<String, ListedBrand>().also { map ->
        brands.forEach { brand -> brand.senders.forEach { map.putIfAbsent(it, brand) } }
    }
    private val byId: Map<String, ListedBrand> = brands.associateBy { it.id }

    /** How many businesses can be recognised; some are listed before their number is known. */
    val known: Int = brands.count { it.senders.isNotEmpty() }

    /** [sender] as [BrandSender.canonical] writes it. */
    fun of(sender: String): ListedBrand? = bySender[sender]

    fun byId(id: String): ListedBrand? = byId[id]

    companion object {
        const val FILE = "brands.json"
        const val LOGOS = "logos"
        private const val FORMAT = 1
        private val ID = Regex("[a-z0-9][a-z0-9-]{0,63}")
        private val COLOR = Regex("#[0-9a-fA-F]{6}")
        private const val MAX_NAME = 60

        /**
         * Reads [json], whose logos are in [dir]. Throws [JSONException] when it isn't a list this
         * version can use. One bad business is left out rather than losing the rest.
         */
        fun parse(json: String, dir: File): BrandPack {
            val root = JSONObject(json)
            if (root.getInt("format") != FORMAT) throw JSONException("Unknown format ${root.getInt("format")}")
            val list = root.getJSONArray("brands")
            val brands = (0 until list.length()).mapNotNull { i -> list.optJSONObject(i)?.let { brand(it, dir) } }
            if (brands.isEmpty()) throw JSONException("No businesses")
            return BrandPack(brands)
        }

        private fun brand(o: JSONObject, dir: File): ListedBrand? {
            val id = o.optString("id").takeIf(ID::matches) ?: return null
            val en = o.optString("en").trim().takeIf { it.isNotEmpty() && it.length <= MAX_NAME } ?: return null
            val fa = o.optString("fa").trim().takeIf { it.isNotEmpty() && it.length <= MAX_NAME } ?: en
            val senders = o.optJSONArray("senders")
            return ListedBrand(
                id = id,
                en = en,
                fa = fa,
                senders = (0 until (senders?.length() ?: 0)).map { senders!!.getString(it) }.filter { it.isNotBlank() }.map(BrandSender::canonical),
                lightArgb = argb(o.optString("light")) ?: return null,
                darkArgb = argb(o.optString("dark")) ?: return null,
                logo = if (o.optBoolean("logo")) File(dir, "$LOGOS/$id.webp") else null,
            )
        }

        private fun argb(hex: String): Int? =
            hex.takeIf(COLOR::matches)?.let { (0xFF000000L or it.drop(1).toLong(16)).toInt() }
    }
}
