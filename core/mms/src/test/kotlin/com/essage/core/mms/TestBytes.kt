package com.essage.core.mms

import java.io.ByteArrayOutputStream

/**
 * Test-only byte builder: Int -> one octet, String -> its UTF-8 bytes (no terminator),
 * ByteArray -> raw bytes. Keeps fixtures readable while staying byte-exact.
 */
fun bytes(vararg items: Any): ByteArray {
    val out = ByteArrayOutputStream()
    for (item in items) {
        when (item) {
            is Int -> {
                require(item in 0..255) { "octet out of range: $item" }
                out.write(item)
            }
            is String -> out.write(item.toByteArray(Charsets.UTF_8))
            is ByteArray -> out.write(item)
            else -> error("unsupported fixture item $item")
        }
    }
    return out.toByteArray()
}

/** Independent uintvar encoder for fixtures (does not use production code). */
fun uv(n: Int): ByteArray {
    if (n < 0x80) return byteArrayOf(n.toByte())
    val groups = ArrayList<Int>()
    var v = n
    while (v > 0) { groups.add(0, v and 0x7F); v = v ushr 7 }
    return ByteArray(groups.size) { i -> (if (i < groups.size - 1) groups[i] or 0x80 else groups[i]).toByte() }
}

/** A multipart entry: HeadersLen, DataLen, Headers (content-type + headers), Data. */
fun entry(headers: ByteArray, data: ByteArray): ByteArray = bytes(uv(headers.size), uv(data.size), headers, data)

fun ByteArray.hex(): String = joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }
