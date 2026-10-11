package com.essage.app

import android.app.Application
import android.content.Context
import com.essage.app.notifications.Notifier
import com.essage.app.receiver.IncomingMessageHandler
import com.essage.app.settings.SettingsStore
import com.essage.core.telephony.IncomingListener
import com.essage.core.telephony.Telephony
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Process-wide singletons, wired by hand. */
class EssageApp : Application() {
    val telephony: Telephony by lazy { Telephony.create(this) }
    val settings: SettingsStore by lazy { SettingsStore(this) }
    val notifier: Notifier by lazy { Notifier(this) }
    val incomingHandler: IncomingMessageHandler by lazy { IncomingMessageHandler(this) }

    /** For work that must outlive a screen, e.g. a receiver's goAsync() job. */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        notifier.createChannels()
        telephony.incomingListener = IncomingListener { message -> incomingHandler.handle(message) }
        // Keep the telephony layer's options in step with the user's settings.
        appScope.launch {
            settings.settings.collect { current ->
                telephony.options.deliveryReports = current.deliveryReports
                telephony.options.autoDownloadMms = current.autoDownloadMms
            }
        }
    }
}

val Context.essageApp: EssageApp get() = applicationContext as EssageApp
