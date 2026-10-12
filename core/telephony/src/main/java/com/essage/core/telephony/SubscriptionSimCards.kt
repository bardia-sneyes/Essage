package com.essage.core.telephony

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SmsManager
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import android.util.Log

/** [SimCards] backed by [SubscriptionManager]. */
internal class SubscriptionSimCards(private val context: Context) : SimCards {

    private val manager: SubscriptionManager?
        get() = context.getSystemService(SubscriptionManager::class.java)

    @SuppressLint("MissingPermission") // checked below
    override fun active(): List<SimCard> {
        if (!granted(Manifest.permission.READ_PHONE_STATE)) return emptyList()
        val infos = try {
            manager?.activeSubscriptionInfoList.orEmpty()
        } catch (e: SecurityException) {
            Log.w(TAG, "Cannot list SIMs", e)
            emptyList()
        }
        return infos
            .sortedBy { it.simSlotIndex }
            .map { info ->
                SimCard(
                    subscriptionId = info.subscriptionId,
                    slotIndex = info.simSlotIndex,
                    label = simLabel(info),
                    number = number(info),
                    color = info.iconTint,
                )
            }
    }

    override fun defaultSmsSubscriptionId(): Int {
        val id = SubscriptionManager.getDefaultSmsSubscriptionId()
        return if (id == SubscriptionManager.INVALID_SUBSCRIPTION_ID) -1 else id
    }

    private fun simLabel(info: SubscriptionInfo): String =
        info.displayName?.toString()?.takeIf { it.isNotBlank() }
            ?: info.carrierName?.toString()?.takeIf { it.isNotBlank() }
            ?: "SIM ${info.simSlotIndex + 1}"

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun number(info: SubscriptionInfo): String? = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (granted(Manifest.permission.READ_PHONE_NUMBERS)) {
                manager?.getPhoneNumber(info.subscriptionId)
            } else {
                null
            }
        } else {
            info.number
        }
    } catch (e: SecurityException) {
        null
    }?.takeIf { it.isNotBlank() }

    /**
     * Our own numbers across SIMs, from every source the system offers (the SIM record,
     * carrier and IMS). Often empty on eSIM and some carriers.
     */
    @SuppressLint("MissingPermission", "HardwareIds")
    @Suppress("DEPRECATION")
    fun ownNumbers(): List<String> {
        val fromSims = try {
            active().mapNotNull { it.number }
        } catch (e: RuntimeException) {
            emptyList()
        }
        val extra = mutableListOf<String>()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && granted(Manifest.permission.READ_PHONE_NUMBERS)) {
                val m = manager
                active().forEach { sim ->
                    listOf(SubscriptionManager.PHONE_NUMBER_SOURCE_CARRIER, SubscriptionManager.PHONE_NUMBER_SOURCE_IMS)
                        .forEach { source -> m?.getPhoneNumber(sim.subscriptionId, source)?.let(extra::add) }
                }
            } else if (granted(Manifest.permission.READ_PHONE_STATE)) {
                context.getSystemService(android.telephony.TelephonyManager::class.java)?.line1Number?.let(extra::add)
            }
        } catch (e: RuntimeException) {
            Log.d(TAG, "Own number lookup failed", e)
        }
        return (fromSims + extra).filter { it.isNotBlank() }.distinct()
    }

    private fun granted(permission: String) =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
}

/** [SmsManager] for [subscriptionId], or the default one for -1. */
@Suppress("DEPRECATION")
internal fun smsManagerFor(context: Context, subscriptionId: Int): SmsManager =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val base = checkNotNull(context.getSystemService(SmsManager::class.java)) { "No SmsManager" }
        if (subscriptionId >= 0) base.createForSubscriptionId(subscriptionId) else base
    } else {
        if (subscriptionId >= 0) SmsManager.getSmsManagerForSubscriptionId(subscriptionId) else SmsManager.getDefault()
    }

/** Loose phone-number equality (formatting, country prefix). */
@Suppress("DEPRECATION") // areSamePhoneNumber needs API 31 and a country code we don't reliably have
internal fun samePhoneNumber(context: Context, a: String, b: String): Boolean =
    android.telephony.PhoneNumberUtils.compare(context, a, b)
