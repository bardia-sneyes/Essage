package com.essage.app.attachments

import android.location.LocationManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CurrentLocationTest {
    @Test
    fun approximateOnlyUsesNetworkProvider() {
        assertEquals(listOf(LocationManager.NETWORK_PROVIDER), CurrentLocation.candidateProviders(fine = false))
    }

    @Test
    fun fineAllowsGpsFirstThenNetworkAndPassive() {
        assertEquals(
            listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER),
            CurrentLocation.candidateProviders(fine = true),
        )
    }

    @Test
    fun fusedProviderComesFirstWhenPresent() {
        assertEquals(
            listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER),
            CurrentLocation.candidateProviders(fine = false, fused = true),
        )
    }

    private fun fix(accuracy: Float?, age: Long = 0L) = Fix(52.370216, 4.895168, accuracy, age)

    @Test
    fun morePreciseFixWins() {
        assertEquals(fix(15f), CurrentLocation.morePrecise(fix(800f), fix(15f)))
        assertEquals(fix(15f), CurrentLocation.morePrecise(fix(15f), fix(null)))
        assertEquals(fix(30f, age = 1_000L), CurrentLocation.morePrecise(fix(30f, age = 9_000L), fix(30f, age = 1_000L)))
    }

    @Test
    fun goodMeansWithin100Metres() {
        assertTrue(CurrentLocation.isGood(fix(100f)))
        assertFalse(CurrentLocation.isGood(fix(101f)))
        assertFalse(CurrentLocation.isGood(fix(null)))
    }

    @Test
    fun staleLastKnownFixesAreRejected() {
        assertNull(CurrentLocation.freshestLastKnown(listOf(fix(10f, age = 6 * 60_000L))))
        assertEquals(fix(50f, age = 20_000L), CurrentLocation.freshestLastKnown(listOf(fix(10f, age = 200_000L), fix(50f, age = 20_000L))))
        assertNull(CurrentLocation.freshestLastKnown(listOf(fix(10f, age = 20_000L)), maxAgeMillis = 10_000L))
    }

    @Test
    fun decimalsFollowTheAccuracy() {
        assertEquals(6, CurrentLocation.decimalsFor(null))
        assertEquals(5, CurrentLocation.decimalsFor(5f))
        assertEquals(4, CurrentLocation.decimalsFor(20f))
        assertEquals(3, CurrentLocation.decimalsFor(1_000f))
        assertEquals(3, CurrentLocation.decimalsFor(50_000f))
        assertEquals(6, CurrentLocation.decimalsFor(0.5f))
    }

    @Test
    fun coordinatesAreRoundedToTheAccuracy() {
        assertEquals(SharedLocation(52.37, 4.895), CurrentLocation.toShared(fix(1_000f)))
        assertEquals(SharedLocation(52.3702, 4.8952), CurrentLocation.toShared(fix(20f)))
        assertEquals(SharedLocation(52.370216, 4.895168), CurrentLocation.toShared(fix(null)))
    }
}
