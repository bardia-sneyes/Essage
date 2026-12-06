package com.essage.app.receiver

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.provider.Settings
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.annotation.MainThread
import androidx.annotation.VisibleForTesting
import androidx.core.app.ServiceCompat
import com.essage.app.essageApp
import com.essage.app.otp.PopupLog

/**
 * Runs Essage at foreground priority while a new text is handled and its code popup is up.
 *
 * SMS_DELIVER is a background broadcast, so its receiver runs with background CPU scheduling:
 * on phones that keep background apps on their slow cores (Samsung does), storing the text and
 * drawing the popup's first frame from a cold start took seconds. A foreground service lifts
 * the whole process. The SMS broadcast lets the SMS app start one from the background, and
 * Android holds back a foreground service's notification for its first ten seconds, so this
 * one, gone with the popup, is normally never seen. It also keeps One UI from freezing Essage
 * while the popup is up: a frozen process leaves the card stuck mid-entrance and deaf to taps.
 *
 * Only worth it when a popup can come: with popups off, or without the "display over other apps"
 * permission, [hold] does nothing, so an ordinary text never starts a service.
 *
 * Holds are tokens: the receiver holds until the text is handled, the popup until it is gone.
 * A token released twice, or after the cap ended every hold, does nothing, so one holder can
 * never release another's hold. Android 14+ (the short service type); older versions run without it.
 */
object IncomingBoost {
    /** One hold; give it back with [release]. */
    class Token internal constructor()

    private val main = Handler(Looper.getMainLooper())
    private val holds = HashSet<Token>()
    private var requested = false
    private var service: IncomingBoostService? = null

    /**
     * Never longer than this, whatever a holder forgets. A popup the user keeps (dragging, picking
     * the code) can outlast Android's ten-second grace; then the quiet notification shows.
     */
    private const val MAX_HOLD_MS = 60_000L
    private val giveUp = Runnable {
        holds.clear()
        finish()
    }

    /** Tests: whether the service is wanted now. */
    @VisibleForTesting
    internal val active: Boolean get() = holds.isNotEmpty()

    /** Tests: drops every hold, e.g. those a failed test left behind. */
    @VisibleForTesting
    @MainThread
    internal fun releaseAllForTest() {
        holds.clear()
        finish()
    }

    /** A popup can show for a code text: popups are on and Essage may draw over other apps. */
    private fun popupsPossible(context: Context): Boolean =
        context.essageApp.settings.current.otpOverlay && Settings.canDrawOverlays(context)

    /**
     * Asks for foreground priority until the returned token is released. Null (nothing to
     * release) when it is not needed or not possible: older Android, no popup, or the system
     * refused the service.
     */
    @MainThread
    fun hold(context: Context): Token? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return null
        if (!popupsPossible(context)) return null
        if (!requested) {
            try {
                context.startForegroundService(Intent(context, IncomingBoostService::class.java))
                requested = true
            } catch (e: Exception) {
                // ForegroundServiceStartNotAllowedException and friends: carry on at background priority.
                Log.i(TAG, "No foreground priority for this text", e)
                PopupLog.add(context, "Priority: not allowed ($e)")
                return null
            }
        }
        val token = Token()
        holds.add(token)
        main.removeCallbacks(giveUp)
        main.postDelayed(giveUp, MAX_HOLD_MS)
        return token
    }

    /** From any thread; null, or a token already released, does nothing. */
    fun release(token: Token?) {
        if (token == null) return
        main.post {
            if (holds.remove(token) && holds.isEmpty()) finish()
        }
    }

    @MainThread
    internal fun attach(started: IncomingBoostService) {
        service = started
        if (holds.isEmpty()) finish()
    }

    @MainThread
    internal fun detach(stopped: IncomingBoostService) {
        if (service === stopped) {
            service = null
            requested = false
        }
    }

    @MainThread
    private fun finish() {
        main.removeCallbacks(giveUp)
        requested = false
        val running = service ?: return // Not started yet: it stops itself in attach().
        service = null
        PopupLog.add(running, "Priority: ended")
        running.finish()
    }

    internal const val TAG = "IncomingBoost"
}

/** The foreground service behind [IncomingBoost]; does nothing but exist. */
class IncomingBoostService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Started with startForegroundService: going foreground is required, even to stop at once.
        try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                essageApp.notifier.receivingNotification(),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE
                } else {
                    0
                },
            )
        } catch (e: Exception) {
            Log.w(IncomingBoost.TAG, "Could not go foreground", e)
            PopupLog.add(this, "Priority: could not go foreground ($e)")
            IncomingBoost.detach(this)
            stopSelf()
            return START_NOT_STICKY
        }
        PopupLog.add(this, "Priority: foreground service running")
        IncomingBoost.attach(this)
        return START_NOT_STICKY
    }

    // A short service gets about three minutes; this one never comes close.
    override fun onTimeout(startId: Int) = onTimeout(startId, 0)

    override fun onTimeout(startId: Int, fgsType: Int) {
        PopupLog.add(this, "Priority: timed out")
        finish()
    }

    override fun onDestroy() {
        IncomingBoost.detach(this)
        super.onDestroy()
    }

    internal fun finish() {
        IncomingBoost.detach(this)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private companion object {
        const val NOTIFICATION_ID = 0x0C0DE
    }
}
