package com.essage.core.telephony

import android.content.Context

/** Outcome of checking a picked attachment against the carrier's MMS size limit. */
sealed interface AttachmentCheck {
    data object Fits : AttachmentCheck

    /** The file can't go out as it is: [sizeBytes] is over the [limitBytes] still free. */
    data class TooLarge(val sizeBytes: Long, val limitBytes: Long) : AttachmentCheck
}

/**
 * Whether files fit one MMS before they are put in the composer. Pictures are always accepted:
 * the sender shrinks them (see MmsMedia.fitImage). Everything else (video, audio, PDFs, contact
 * cards...) goes out byte for byte, so it must fit next to what is already attached.
 */
object AttachmentRules {

    /** Room kept for the PDU headers, SMIL and a short text, as the sender does. */
    const val OVERHEAD_BYTES = 8 * 1024L

    /** Room a shrunk picture is assumed to take when other files are added next to it. */
    const val PICTURE_ESTIMATE_BYTES = 48 * 1024L

    /** The carrier's MMS size limit for [subscriptionId] (-1: the default SIM), with a 300 KB fallback. */
    fun maxMessageBytes(context: Context, subscriptionId: Int): Long =
        MmsLimits.forSubscription(context, subscriptionId).maxMessageBytes.toLong()

    /**
     * Whether the SIM can send MMS at all: false when its carrier config turns MMS off. Unknown
     * (no config) counts as yes. A binder call: read it off the UI thread.
     */
    fun mmsEnabled(context: Context, subscriptionId: Int): Boolean =
        MmsLimits.forSubscription(context, subscriptionId).mmsEnabled

    /** Pictures can be recompressed; nothing else can. */
    fun isShrinkable(contentType: String): Boolean = contentType.lowercase().startsWith("image/")

    /**
     * Checks a new attachment of [sizeBytes] (null: unknown, let the sender decide) against
     * [maxMessageBytes], given the [attachedBytes] already taken by other files in the message.
     */
    fun check(contentType: String, sizeBytes: Long?, maxMessageBytes: Long, attachedBytes: Long = 0L): AttachmentCheck {
        if (isShrinkable(contentType) || sizeBytes == null) return AttachmentCheck.Fits
        val free = (maxMessageBytes - OVERHEAD_BYTES - attachedBytes).coerceAtLeast(0L)
        return if (sizeBytes <= free) AttachmentCheck.Fits else AttachmentCheck.TooLarge(sizeBytes, free)
    }

    /** Bytes the [attached] files (type to size, null when unknown) take in a message. */
    fun attachedBytes(attached: List<Pair<String, Long?>>): Long =
        attached.sumOf { (type, size) -> if (isShrinkable(type)) PICTURE_ESTIMATE_BYTES else size ?: 0L }

    /** Longest voice note (AMR-NB at 12.2 kbit/s, about 1.6 KB a second) that fits [maxMessageBytes]. */
    fun maxVoiceSeconds(maxMessageBytes: Long, attachedBytes: Long = 0L): Int {
        val free = maxMessageBytes - OVERHEAD_BYTES - attachedBytes
        return (free / AMR_BYTES_PER_SECOND).toInt().coerceIn(0, MAX_VOICE_SECONDS)
    }

    private const val AMR_BYTES_PER_SECOND = 1_600L
    private const val MAX_VOICE_SECONDS = 180
}
