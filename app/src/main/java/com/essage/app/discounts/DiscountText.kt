package com.essage.app.discounts

import android.content.Context
import androidx.annotation.PluralsRes
import com.essage.app.R
import com.essage.app.bank.MoneyText
import com.essage.app.util.TimeFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** What the list says about an offer, in the app's language. In Persian its numbers are Persian too; the code stays as typed. */
internal object DiscountText {
    /** "200K Tomans off", "Up to 70% off", "Free delivery". */
    fun gain(context: Context, offer: DiscountOffer): String {
        val d = offer.discount
        val value = value(context, offer)
        return when {
            value != null -> context.getString(if (d.upTo) R.string.discounts_up_to_off else R.string.discounts_off, value)
            d.freeDelivery -> context.getString(R.string.discounts_free_delivery)
            else -> context.getString(R.string.discounts_code)
        }
    }

    private fun value(context: Context, offer: DiscountOffer): String? {
        val d = offer.discount
        return d.amountRials?.let { MoneyText.tomans(context, it) }
            ?: d.percent?.let { context.getString(R.string.discounts_percent, MoneyText.digits(context, it.toString())) }
    }

    /** "Orders over 500K Tomans · Works 2 times", or null with nothing to add. */
    fun details(context: Context, offer: DiscountOffer): String? {
        val d = offer.discount
        return listOfNotNull(
            d.minRials?.let { context.getString(R.string.discounts_min, MoneyText.tomans(context, it)) },
            d.capRials?.let { context.getString(R.string.discounts_cap, MoneyText.tomans(context, it)) },
            context.getString(R.string.discounts_free_delivery).takeIf { d.freeDelivery && value(context, offer) != null },
            d.uses?.let { count(context, R.plurals.discounts_uses, it) },
        ).takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }

    /** "Ends tomorrow", "Ends Mon 21 Dec", or how long ago it was sent when the text gives no end. */
    fun end(context: Context, offer: DiscountOffer, now: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val today = dayOf(now, zone)
        val ends = offer.discount.ends
        if (ends == null) {
            val days = ChronoUnit.DAYS.between(dayOf(offer.sentMillis, zone), today).toInt()
            return if (days <= 0) context.getString(R.string.discounts_undated_today) else count(context, R.plurals.discounts_undated, days)
        }
        return when (ChronoUnit.DAYS.between(today, ends)) {
            0L -> context.getString(R.string.discounts_ends_today)
            1L -> context.getString(R.string.discounts_ends_tomorrow)
            else -> {
                val noon = ends.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
                context.getString(R.string.discounts_ends, MoneyText.digits(context, TimeFormat.dayLabel(noon, now, zone)))
            }
        }
    }

    /** It stops working today or tomorrow. */
    fun isLastChance(offer: DiscountOffer, now: Long, zone: ZoneId = ZoneId.systemDefault()): Boolean =
        offer.discount.ends?.let { it <= dayOf(now, zone).plusDays(1) } ?: false

    fun count(context: Context, codes: Int): String = count(context, R.plurals.discounts_count, codes)

    private fun count(context: Context, @PluralsRes id: Int, n: Int): String =
        context.resources.getQuantityString(id, n, MoneyText.digits(context, n.toString()))

    private fun dayOf(millis: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
}
