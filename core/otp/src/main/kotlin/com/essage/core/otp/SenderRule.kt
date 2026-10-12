package com.essage.core.otp

/**
 * What the user told us about one sender's codes ("That's not the code"). Passed into
 * [OtpDetector.detect] by the caller; this module stores nothing.
 */
sealed interface SenderOtpRule {

    /** This sender never sends codes: nothing is detected. */
    data object Never : SenderOtpRule

    /**
     * Take the [index]th number in the message (0-based, in reading order, see
     * [OtpDetector.numbers]). [length] is the digit count of the number that was picked: if the
     * number at [index] has another length (the template changed) the first number of that
     * length is taken instead, and if there is none the normal heuristics decide.
     */
    data class Pick(val index: Int, val length: Int) : SenderOtpRule
}

/** Applies a [SenderOtpRule.Pick] to the numbers of a body. Pure. */
internal object SenderRules {

    /** The number the rule selects (full confidence), or null to fall back to the heuristics. */
    fun pick(rule: SenderOtpRule.Pick, numbers: List<OtpMatch>): OtpMatch? {
        val at = numbers.getOrNull(rule.index)
        if (at != null && at.code.length == rule.length) return at.copy(confidence = 1f)
        return numbers.firstOrNull { it.code.length == rule.length }?.copy(confidence = 1f)
    }
}
