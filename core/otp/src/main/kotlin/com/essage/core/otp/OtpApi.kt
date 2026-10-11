package com.essage.core.otp

/** A one-time code found in a message. [start]/[end] index into the original body. */
data class OtpMatch(
    val code: String,
    /** 0..1. Callers show the popup at or above [OtpDetector.POPUP_THRESHOLD]. */
    val confidence: Float,
    val start: Int,
    val end: Int,
)
