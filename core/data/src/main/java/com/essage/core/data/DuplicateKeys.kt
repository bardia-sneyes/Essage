package com.essage.core.data

/**
 * 64-bit fingerprints used to skip messages that are already on the phone when restoring.
 * Pure Kotlin; FNV-1a over a canonical string, so a set of a few hundred thousand fits in memory.
 */
internal object DuplicateKeys {

    /** Same normalized address, same date (millis), same body, same box type. */
    fun sms(address: String?, dateMillis: Long, body: String?, type: Int): Long =
        fnv1a("sms\u0000${ParticipantKey.normalize(address.orEmpty())}\u0000$dateMillis\u0000$type\u0000${body.orEmpty()}")

    /**
     * MMS: conversation ([ParticipantKey] of the thread), date (the provider keeps seconds), box
     * and MMSC message id. Part text is left out so existing MMS can be fingerprinted without
     * reading every part on the phone.
     */
    fun mms(participantKey: String, dateSeconds: Long, box: Int, messageId: String?): Long =
        fnv1a("mms\u0000$participantKey\u0000$dateSeconds\u0000$box\u0000${messageId.orEmpty()}")

    fun fnv1a(value: String): Long {
        var hash = -0x340d631b7bdddcdbL // 0xcbf29ce484222325
        for (ch in value) {
            // Both bytes of the UTF-16 unit, so non-Latin text hashes well.
            hash = (hash xor (ch.code and 0xff).toLong()) * 0x100000001b3L
            hash = (hash xor (ch.code ushr 8).toLong()) * 0x100000001b3L
        }
        return hash
    }
}

/** Restore-side bookkeeping: what is already there, and what this import added. */
internal class DuplicateSet(initial: Collection<Long> = emptyList()) {
    private val keys = HashSet<Long>(initial)

    /** True when [key] was new (and is now remembered). */
    fun add(key: Long): Boolean = keys.add(key)

    operator fun contains(key: Long): Boolean = key in keys

    val size: Int get() = keys.size
}
