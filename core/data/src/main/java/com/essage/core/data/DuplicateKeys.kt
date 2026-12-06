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
     * reading every part on the phone; [text] tells apart two messages that collide on this key
     * (no message id, same second) and is only computed then.
     */
    fun mms(participantKey: String, dateSeconds: Long, box: Int, messageId: String?): Long =
        fnv1a("mms\u0000$participantKey\u0000$dateSeconds\u0000$box\u0000${messageId.orEmpty()}")

    /**
     * Fingerprint of an MMS's text: the plain-text [parts] in order, so the same message read
     * from the provider or from a backup hashes the same. Null parts and blanks do not count.
     */
    fun text(parts: List<String?>): Long =
        fnv1a("text\u0000" + parts.filter { !it.isNullOrEmpty() }.joinToString("\u0000"))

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

/**
 * Restore-side bookkeeping: what is already there, and what this import added. Keys live in one
 * open-addressing `LongArray` (about 16 bytes per message at most, against 40+ for a boxed
 * `HashSet<Long>`), so a phone with a million texts needs tens of megabytes, not hundreds.
 */
internal class DuplicateSet(initial: Collection<Long> = emptyList()) {
    private var table = LongArray(tableSizeFor(maxOf(initial.size, 1024)))
    private var used = BooleanArray(table.size)
    private var count = 0

    init {
        initial.forEach(::add)
    }

    /** True when [key] was new (and is now remembered). */
    fun add(key: Long): Boolean {
        if ((count + 1) * 2 > table.size) grow()
        val slot = find(table, used, key)
        if (used[slot]) return false
        table[slot] = key
        used[slot] = true
        count++
        return true
    }

    operator fun contains(key: Long): Boolean = used[find(table, used, key)]

    val size: Int get() = count

    private fun grow() {
        val oldTable = table
        val oldUsed = used
        table = LongArray(oldTable.size * 2)
        used = BooleanArray(table.size)
        for (i in oldTable.indices) {
            if (oldUsed[i]) {
                val slot = find(table, used, oldTable[i])
                table[slot] = oldTable[i]
                used[slot] = true
            }
        }
    }

    private companion object {
        fun tableSizeFor(capacity: Int): Int {
            var size = 16
            while (size < capacity * 2) size = size shl 1
            return size
        }

        /** The slot holding [key], or the free slot where it belongs. */
        fun find(table: LongArray, used: BooleanArray, key: Long): Int {
            val mask = table.size - 1
            // Spread the bits: FNV keys are already well mixed, but a cheap multiply costs nothing.
            var slot = ((key * -0x61c8864680b583ebL) ushr 32).toInt() and mask
            while (used[slot] && table[slot] != key) slot = (slot + 1) and mask
            return slot
        }
    }
}
