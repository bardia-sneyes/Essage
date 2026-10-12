package com.essage.core.mms

import java.nio.charset.Charset

/**
 * IANA MIBenum <-> [Charset] mapping used by WSP/MMS charset parameters.
 *
 * Named `MibCharsets` (not `Charsets`) so a star import of this package does not shadow
 * [kotlin.text.Charsets].
 */
object MibCharsets {
    const val US_ASCII = 3
    const val ISO_8859_1 = 4
    const val SHIFT_JIS = 17
    const val EUC_JP = 18
    const val EUC_KR = 38
    const val ISO_2022_JP = 39
    const val UTF_8 = 106
    const val GBK = 113
    const val GB18030 = 114
    const val UCS_2 = 1000
    const val UTF_16BE = 1013
    const val UTF_16LE = 1014
    const val UTF_16 = 1015
    const val UTF_32 = 1017
    const val UTF_32BE = 1018
    const val UTF_32LE = 1019
    const val GB2312 = 2025
    const val BIG5 = 2026
    const val KOI8_R = 2084

    private val names: Map<Int, String> = buildMap {
        put(US_ASCII, "US-ASCII")
        put(ISO_8859_1, "ISO-8859-1")
        // ISO-8859-2 .. ISO-8859-9 are MIBenum 5..12.
        for (i in 2..9) put(i + 3, "ISO-8859-$i")
        put(13, "ISO-8859-10")
        put(109, "ISO-8859-13")
        put(110, "ISO-8859-14")
        put(111, "ISO-8859-15")
        put(112, "ISO-8859-16")
        put(SHIFT_JIS, "Shift_JIS")
        put(EUC_JP, "EUC-JP")
        put(36, "EUC-KR") // KS_C_5601-1987; EUC-KR is the practical decoder
        put(EUC_KR, "EUC-KR")
        put(ISO_2022_JP, "ISO-2022-JP")
        put(UTF_8, "UTF-8")
        put(GBK, "GBK")
        put(GB18030, "GB18030")
        put(UCS_2, "UTF-16BE")
        put(UTF_16BE, "UTF-16BE")
        put(UTF_16LE, "UTF-16LE")
        put(UTF_16, "UTF-16")
        put(UTF_32, "UTF-32")
        put(UTF_32BE, "UTF-32BE")
        put(UTF_32LE, "UTF-32LE")
        put(GB2312, "GB2312")
        put(BIG5, "Big5")
        put(KOI8_R, "KOI8-R")
        for (i in 0..8) put(2250 + i, "windows-${1250 + i}")
    }

    /** Returns the charset for a MIBenum, or null when unknown or unavailable on this JVM. */
    fun forMib(mib: Int): Charset? {
        val name = names[mib] ?: return null
        return try {
            Charset.forName(name)
        } catch (e: Exception) {
            null
        }
    }

    /** Reverse lookup by charset name or alias (case-insensitive); null when not mapped. */
    fun mibFor(name: String): Int? {
        val wanted = try {
            Charset.forName(name.trim())
        } catch (e: Exception) {
            return name.trim().toIntOrNull()
        }
        // Prefer the canonical entries (e.g. UTF-16BE -> 1013 rather than UCS-2's 1000).
        val preferred = listOf(UTF_8, US_ASCII, ISO_8859_1, UTF_16, UTF_16BE, UTF_16LE, EUC_KR)
        for (mib in preferred) if (forMib(mib) == wanted) return mib
        return names.keys.sorted().firstOrNull { forMib(it) == wanted }
    }

    /** True when [mib] is a 16-bit unit encoding (affects NUL terminator handling). */
    internal fun isWide(mib: Int): Boolean = mib == UCS_2 || mib == UTF_16 || mib == UTF_16BE || mib == UTF_16LE

    internal fun isUtf32(mib: Int): Boolean = mib == UTF_32 || mib == UTF_32BE || mib == UTF_32LE
}
