package com.essage.app.attachments

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.Looper
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executor
import kotlin.coroutines.resume

/**
 * One fix from the platform [LocationManager] (no Play Services): a fresh one when it comes
 * within the timeout, otherwise the most recent known one.
 */
object CurrentLocation {

    fun hasPermission(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /**
     * Providers to try, best first. GPS and passive need the fine permission; with only
     * Approximate granted, asking them throws a SecurityException, so only network is used.
     */
    internal fun candidateProviders(fine: Boolean): List<String> =
        if (fine) {
            listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
        } else {
            listOf(LocationManager.NETWORK_PROVIDER)
        }

    @SuppressLint("MissingPermission")
    suspend fun get(context: Context, timeoutMillis: Long = 15_000L): SharedLocation? {
        if (!hasPermission(context)) return null
        val manager = context.getSystemService(LocationManager::class.java) ?: return null
        val fine = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val providers = candidateProviders(fine)
            .filter { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }
        val lastKnown = providers.mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }
        val fresh = withTimeoutOrNull(timeoutMillis) {
            val provider = providers.firstOrNull { it != LocationManager.PASSIVE_PROVIDER } ?: return@withTimeoutOrNull null
            // A provider can still refuse (permission revoked meanwhile); fall back to the last fix.
            try {
                single(context, manager, provider)
            } catch (e: SecurityException) {
                null
            }
        }
        // A stale last fix is still better than nothing indoors; the user sees it before sending.
        val best = fresh ?: lastKnown
        return best?.let { SharedLocation(it.latitude, it.longitude) }
    }

    @SuppressLint("MissingPermission")
    private suspend fun single(context: Context, manager: LocationManager, provider: String): Location? =
        suspendCancellableCoroutine { cont ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val signal = CancellationSignal()
                cont.invokeOnCancellation { signal.cancel() }
                val executor: Executor = context.mainExecutor
                manager.getCurrentLocation(provider, signal, executor) { location -> if (cont.isActive) cont.resume(location) }
            } else {
                val listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        manager.removeUpdates(this)
                        if (cont.isActive) cont.resume(location)
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) = Unit
                    override fun onProviderEnabled(provider: String) = Unit
                    override fun onProviderDisabled(provider: String) = Unit
                }
                cont.invokeOnCancellation { manager.removeUpdates(listener) }
                @Suppress("DEPRECATION")
                manager.requestSingleUpdate(provider, listener, Looper.getMainLooper())
            }
        }
}
