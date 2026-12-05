package com.essage.app.attachments

import android.location.LocationManager
import org.junit.Assert.assertEquals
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
}
