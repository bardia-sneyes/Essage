package com.essage.core.data

import com.essage.core.otp.SenderOtpRule
import kotlinx.coroutines.flow.Flow

/** All per-sender code rules at one moment, looked up by address. Pure and immutable. */
class OtpRuleSet(private val byKey: Map<String, SenderOtpRule> = emptyMap()) {

    val size: Int get() = byKey.size

    /** The rule for [address], matched the way conversations are (see [ParticipantKey]). */
    fun ruleFor(address: String?): SenderOtpRule? {
        if (address == null) return null
        val key = ParticipantKey.normalize(address)
        return if (key.isEmpty()) null else byKey[key]
    }

    companion object {
        val EMPTY = OtpRuleSet()
    }
}

/**
 * "That's not the code": which number to take from a sender's messages, or that the sender never
 * sends codes. Applied by `OtpDetector.detect(body, sender, rule)`; this only stores the rules.
 */
interface OtpSenderRules {

    /** The rules, re-emitted on every change. */
    fun changes(): Flow<OtpRuleSet>

    /** Current rules. Reads the database on first use; call off the main thread. */
    fun current(): OtpRuleSet

    /** Remembers [rule] for [address]; replaces an earlier one. A blank address is ignored. */
    suspend fun set(address: String, rule: SenderOtpRule)

    /** Forgets the rule for [address]. */
    suspend fun clear(address: String)
}
