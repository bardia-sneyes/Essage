package com.essage.app.attachments

import java.util.Locale

/** A shared place: a latitude and longitude in degrees. */
data class SharedLocation(val latitude: Double, val longitude: Double) {
    /** "52.370216, 4.895168" */
    val label: String get() = String.format(Locale.US, "%.5f, %.5f", latitude, longitude)

    val mapsUrl: String get() = LocationText.mapsUrl(latitude, longitude)
}

/**
 * A location goes out as plain text any phone can read: "📍 <lat>,<lon> https://maps.google.com/?q=lat,lon".
 * No map SDK: the bubble recognises the link (ours or anyone's maps.google.com ?q= link, or a
 * geo: URI) and draws a small card for it.
 */
object LocationText {
    const val PIN = "📍"

    fun mapsUrl(latitude: Double, longitude: Double): String {
        val pair = coordinates(latitude, longitude)
        return "https://maps.google.com/?q=$pair"
    }

    fun build(latitude: Double, longitude: Double): String {
        require(latitude in -90.0..90.0 && longitude in -180.0..180.0) { "Not a location: $latitude,$longitude" }
        return "$PIN ${coordinates(latitude, longitude)} ${mapsUrl(latitude, longitude)}"
    }

    /** The first location link in [text], or null. */
    fun parse(text: String): SharedLocation? {
        val match = mapsLink.find(text) ?: geoUri.find(text) ?: return null
        var latitude = match.groupValues[1].toDoubleOrNull() ?: return null
        var longitude = match.groupValues[2].toDoubleOrNull() ?: return null
        if (latitude == 0.0 && longitude == 0.0 && match.groupValues.size > 3) {
            // geo:0,0?q=lat,lon is how other apps share a pin: the real place is in q. Plain geo:0,0 is a placeholder.
            val pin = geoQuery.find(match.groupValues[3]) ?: return null
            latitude = pin.groupValues[1].toDoubleOrNull() ?: return null
            longitude = pin.groupValues[2].toDoubleOrNull() ?: return null
        }
        if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return null
        return SharedLocation(latitude, longitude)
    }

    /** Six decimals is about 10 cm, more than any phone fix is worth. */
    private fun coordinates(latitude: Double, longitude: Double): String =
        String.format(Locale.US, "%.6f,%.6f", latitude, longitude)

    private const val NUMBER = "(-?\\d{1,3}(?:\\.\\d+)?)"

    private val mapsLink = Regex(
        "(?i)https?://(?:www\\.)?(?:maps\\.google\\.[a-z.]+/(?:maps)?|google\\.[a-z.]+/maps)/?\\?(?:[^\\s]*&)?q=$NUMBER(?:,|%2C)\\s?$NUMBER",
    )
    private val geoUri = Regex("(?i)\\bgeo:$NUMBER,$NUMBER([?][^\\s]*)?")
    private val geoQuery = Regex("(?i)(?:[?&])q=$NUMBER(?:,|%2C)\\s?$NUMBER")
}
