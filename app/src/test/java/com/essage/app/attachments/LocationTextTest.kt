package com.essage.app.attachments

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

class LocationTextTest {

    @Test
    fun buildsPinCoordinatesAndLink() {
        assertEquals(
            "📍 52.370216,4.895168 https://maps.google.com/?q=52.370216,4.895168",
            LocationText.build(52.3702157, 4.8951679),
        )
    }

    @Test
    fun buildsWithDotsEvenInAPersianOrGermanLocale() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            assertEquals("https://maps.google.com/?q=-33.856800,151.215300", LocationText.mapsUrl(-33.8568, 151.2153))
            Locale.setDefault(Locale.forLanguageTag("fa-IR"))
            assertEquals("https://maps.google.com/?q=35.689200,51.389000", LocationText.mapsUrl(35.6892, 51.389))
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test
    fun parsesWhatItBuilds() {
        assertEquals(SharedLocation(-33.8568, 151.2153), LocationText.parse(LocationText.build(-33.8568, 151.2153)))
    }

    @Test
    fun parsesOtherMapsLinksAndGeoUris() {
        assertEquals(SharedLocation(40.7128, -74.006), LocationText.parse("Meet here https://www.google.com/maps?q=40.7128,-74.006 ok"))
        assertEquals(SharedLocation(1.5, 2.0), LocationText.parse("http://maps.google.co.uk/maps?hl=en&q=1.5%2C2"))
        assertEquals(SharedLocation(48.8584, 2.2945), LocationText.parse("geo:48.8584,2.2945?z=17"))
    }

    @Test
    fun geoUriWithZeroPlaceholderUsesTheQueryPin() {
        assertEquals(SharedLocation(48.8584, 2.2945), LocationText.parse("geo:0,0?q=48.8584,2.2945(Eiffel+Tower)"))
        assertEquals(SharedLocation(48.8584, 2.2945), LocationText.parse("geo:0,0?z=5&q=48.8584,2.2945"))
        assertNull(LocationText.parse("geo:0,0?q=Eiffel+Tower"))
        assertNull(LocationText.parse("geo:0,0"))
    }

    @Test
    fun ignoresTextWithoutCoordinates() {
        assertNull(LocationText.parse("Let's meet at the station"))
        assertNull(LocationText.parse("https://maps.google.com/?q=Eiffel+Tower"))
        assertNull(LocationText.parse("https://example.com/?q=1,2"))
    }

    @Test
    fun rejectsOutOfRange() {
        assertNull(LocationText.parse("https://maps.google.com/?q=91,10"))
        assertNull(LocationText.parse("geo:10,181"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun refusesToBuildNonsense() {
        LocationText.build(100.0, 0.0)
    }

    @Test
    fun labelIsShort() {
        assertEquals("52.37022, 4.89517", SharedLocation(52.3702157, 4.8951679).label)
    }
}
