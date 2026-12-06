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
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume
import kotlin.math.ceil
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToLong

/** A position reading, apart from the platform [Location], so the choosing rules are plain JVM. */
internal data class Fix(
    val latitude: Double,
    val longitude: Double,
    /** Radius in metres the platform is 68% sure of; null when it doesn't say. */
    val accuracyMeters: Float?,
    /** How long ago the reading was taken. */
    val ageMillis: Long,
)

/**
 * One fix from the platform [LocationManager] (no Play Services). Every enabled provider (GPS,
 * network, and the platform fused provider on Android 12+) is asked at once; the first good fix
 * wins, a coarse early one waits a moment for a better one. Only when none arrives within the
 * timeout is the last known fix used, and then only if it is recent. Coordinates are rounded to
 * the accuracy, so a 1 km network fix isn't shared as if it were exact.
 */
object CurrentLocation {

    /** A fix at least this precise needs no better one. */
    private const val GOOD_ACCURACY_METERS = 100f

    /** How long a coarse first fix waits for a more precise one from another provider. */
    private const val GRACE_MILLIS = 3_000L

    /** A last-known fix this young and this precise is used without waiting for a new one. */
    private const val INSTANT_AGE_MILLIS = 10_000L

    /** A last-known fix older than this is not worth sharing as "where I am". */
    private const val STALE_AFTER_MILLIS = 5 * 60_000L

    fun hasPermission(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /**
     * Providers to try, best first. GPS and passive need the fine permission; with only
     * Approximate granted, asking them throws a SecurityException, so only network is used.
     * [fused] puts the platform fused provider (Android 12+, when present) in front.
     */
    internal fun candidateProviders(fine: Boolean, fused: Boolean = false): List<String> {
        val base = if (fine) {
            listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
        } else {
            listOf(LocationManager.NETWORK_PROVIDER)
        }
        return if (fused) listOf(LocationManager.FUSED_PROVIDER) + base else base
    }

    /** The more precise of two fixes; a fix with unknown accuracy loses, a tie goes to the newer. */
    internal fun morePrecise(a: Fix, b: Fix): Fix {
        val accuracyA = a.accuracyMeters ?: Float.MAX_VALUE
        val accuracyB = b.accuracyMeters ?: Float.MAX_VALUE
        return when {
            accuracyA < accuracyB -> a
            accuracyB < accuracyA -> b
            a.ageMillis <= b.ageMillis -> a
            else -> b
        }
    }

    internal fun isGood(fix: Fix): Boolean = fix.accuracyMeters?.let { it <= GOOD_ACCURACY_METERS } == true

    /** The newest last-known fix that is not stale; null when every one is too old. */
    internal fun freshestLastKnown(fixes: List<Fix>, maxAgeMillis: Long = STALE_AFTER_MILLIS): Fix? =
        fixes.filter { it.ageMillis <= maxAgeMillis }.minByOrNull { it.ageMillis }

    /** Decimal places that don't claim more precision than [accuracyMeters] (3 to 6; 6 when unknown). */
    internal fun decimalsFor(accuracyMeters: Float?): Int {
        if (accuracyMeters == null || accuracyMeters <= 0f) return 6
        val degrees = accuracyMeters / METERS_PER_DEGREE
        return ceil(-log10(degrees)).toInt().coerceIn(3, 6)
    }

    /** [fix] as a shared place, its coordinates rounded to what its accuracy supports. */
    internal fun toShared(fix: Fix): SharedLocation {
        val scale = 10.0.pow(decimalsFor(fix.accuracyMeters))
        fun round(value: Double) = (value * scale).roundToLong() / scale
        return SharedLocation(round(fix.latitude), round(fix.longitude))
    }

    @SuppressLint("MissingPermission")
    suspend fun get(context: Context, timeoutMillis: Long = 15_000L): SharedLocation? {
        if (!hasPermission(context)) return null
        val manager = context.getSystemService(LocationManager::class.java) ?: return null
        val fine = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        // Provider state and last-known fixes are binder calls: not on the UI thread.
        val (providers, lastKnown) = withContext(Dispatchers.IO) {
            val fused = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                runCatching { manager.hasProvider(LocationManager.FUSED_PROVIDER) }.getOrDefault(false)
            val enabled = candidateProviders(fine, fused)
                .filter { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }
            enabled to enabled.mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }.map(::fixOf)
        }
        freshestLastKnown(lastKnown, INSTANT_AGE_MILLIS)?.takeIf(::isGood)?.let { return toShared(it) }
        val racers = providers.filter { it != LocationManager.PASSIVE_PROVIDER }
        var best: Fix? = null
        withTimeoutOrNull(timeoutMillis) {
            race(context, manager, racers) { best = it }
        }
        // Without a live fix a recent last-known one will do; an old one would be a wrong place.
        return (best ?: freshestLastKnown(lastKnown))?.let(::toShared)
    }

    /** Asks every [providers] entry at once and reports each improvement to [onBest]. */
    @SuppressLint("MissingPermission")
    private suspend fun race(context: Context, manager: LocationManager, providers: List<String>, onBest: (Fix) -> Unit) {
        if (providers.isEmpty()) return
        coroutineScope {
            val fixes = Channel<Fix>(Channel.UNLIMITED)
            val running = AtomicInteger(providers.size)
            val jobs = providers.map { provider ->
                launch {
                    try {
                        single(context, manager, provider)?.let { fixes.trySend(fixOf(it)) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // A provider can refuse (permission revoked meanwhile): the others still count.
                    } finally {
                        if (running.decrementAndGet() == 0) fixes.close()
                    }
                }
            }
            val first = fixes.receiveCatching().getOrNull()
            if (first != null) {
                var best: Fix = first
                onBest(best)
                if (!isGood(best)) {
                    withTimeoutOrNull(GRACE_MILLIS) {
                        for (fix in fixes) {
                            best = morePrecise(best, fix)
                            onBest(best)
                            if (isGood(best)) break
                        }
                    }
                }
            }
            jobs.forEach { it.cancel() }
        }
    }

    private fun fixOf(location: Location) = Fix(
        latitude = location.latitude,
        longitude = location.longitude,
        accuracyMeters = if (location.hasAccuracy()) location.accuracy else null,
        ageMillis = ((SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos) / 1_000_000L).coerceAtLeast(0L),
    )

    private const val METERS_PER_DEGREE = 111_320f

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
