package com.essage.app.lock

import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import android.util.Log
import com.essage.app.settings.AppSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Whether Essage is locked behind the fingerprint, face or screen lock. It starts locked when
 * the lock is on, and locks again once the app has been away for the chosen time.
 */
class AppLock(
    private val settings: () -> AppSettings,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
) {
    private val _locked = MutableStateFlow(settings().appLock)
    val locked: StateFlow<Boolean> = _locked.asStateFlow()

    private var awaySince: Long? = null

    /**
     * The system's own unlock screen is showing: Essage leaving the foreground for it is not the
     * user going away.
     */
    @Volatile
    private var authenticating = false

    /** Every Essage screen went to the background. */
    fun onBackground() {
        if (!authenticating && settings().appLock) awaySince = clock()
    }

    /** An Essage screen came back. */
    fun onForeground() {
        val since = awaySince ?: return
        awaySince = null
        val current = settings()
        if (current.appLock && clock() - since >= current.lockAfter.millis) _locked.value = true
    }

    /** The lock was turned off: nothing stays locked. */
    fun onSettingChanged(enabled: Boolean) {
        if (!enabled) {
            _locked.value = false
            awaySince = null
        }
    }

    fun unlock() {
        awaySince = null
        _locked.value = false
    }

    /**
     * Shows the system's unlock prompt (fingerprint or face, falling back to the screen lock).
     * [onResult] gets true on success, false when the user backs out or it fails.
     */
    fun authenticate(context: Context, title: String, onResult: (Boolean) -> Unit) {
        val cancel = CancellationSignal()
        val builder = BiometricPrompt.Builder(context).setTitle(title)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setAllowedAuthenticators(AUTHENTICATORS)
        } else {
            @Suppress("DEPRECATION")
            builder.setDeviceCredentialAllowed(true)
        }
        authenticating = true
        try {
            builder.build().authenticate(
                cancel,
                context.mainExecutor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        authenticating = false
                        awaySince = null
                        onResult(true)
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        authenticating = false
                        awaySince = null
                        onResult(false)
                    }
                },
            )
        } catch (e: RuntimeException) {
            // No enrolled lock, or the prompt can't show right now.
            Log.w(TAG, "Unlock prompt failed", e)
            authenticating = false
            onResult(false)
        }
    }

    companion object {
        private const val TAG = "AppLock"

        private val AUTHENTICATORS: Int
            get() = BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL

        /** The phone has a screen lock at all; without one the unlock prompt can never succeed. */
        fun isDeviceSecure(context: Context): Boolean =
            context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true

        /** The phone has a screen lock (PIN, pattern, password) the prompt can fall back to. */
        fun canLock(context: Context): Boolean {
            val secure = isDeviceSecure(context)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val manager = context.getSystemService(BiometricManager::class.java) ?: return secure
                return try {
                    manager.canAuthenticate(AUTHENTICATORS) == BiometricManager.BIOMETRIC_SUCCESS
                } catch (e: SecurityException) {
                    // Never crash Settings over the question: the screen lock still answers it.
                    Log.w(TAG, "Can't ask about biometrics", e)
                    secure
                }
            }
            return secure
        }
    }
}
