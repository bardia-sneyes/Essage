package com.essage.app

import android.app.Application
import android.content.Context
import android.util.Log
import com.essage.app.notifications.Notifier
import com.essage.app.otp.CodeCleanup
import com.essage.app.receiver.IncomingMessageHandler
import com.essage.app.settings.BackupController
import com.essage.app.settings.SettingsStore
import com.essage.core.data.EssageData
import com.essage.core.intelligence.Intelligence
import com.essage.core.intelligence.MessageIntelligence
import com.essage.core.intelligence.RuleCategorizer
import com.essage.core.intelligence.SpamAwareCategorizer
import com.essage.core.intelligence.SpamFilter
import com.essage.core.telephony.IncomingListener
import com.essage.core.telephony.Telephony
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Process-wide singletons, wired by hand. */
class EssageApp : Application() {
    val telephony: Telephony by lazy { Telephony.create(this) }
    val settings: SettingsStore by lazy { SettingsStore(this) }
    val notifier: Notifier by lazy { Notifier(this) }
    val incomingHandler: IncomingMessageHandler by lazy { IncomingMessageHandler(this) }

    /** Pins, archive, mutes, blocked senders, scheduled messages and backup. */
    val data: EssageData by lazy { EssageData.create(this) }

    /** Runs export / import outside any screen so leaving Settings doesn't cancel them. */
    val backup: BackupController by lazy { BackupController(data.backup, appScope) }

    /** For work that must outlive a screen, e.g. a receiver's goAsync() job. */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        notifier.createChannels()
        // Every categorizer call (inbox, notifications, replies) sees the user's spam lists.
        Intelligence.install(MessageIntelligence(categorizer = SpamAwareCategorizer(RuleCategorizer(), ::spamFilter)))
        telephony.incomingListener = IncomingListener { message -> incomingHandler.handle(message) }
        // Creating the data layer re-arms scheduled messages and sends anything overdue.
        appScope.launch { data }
        // Auto-delete old codes: re-arm the alarm and sweep once at start and whenever the setting changes.
        appScope.launch {
            settings.settings.map { it.otpAutoDelete }.distinctUntilChanged().collect { setting ->
                CodeCleanup.schedule(this@EssageApp, setting)
                try {
                    CodeCleanup.run(this@EssageApp)
                } catch (e: Exception) {
                    Log.w("EssageApp", "Code cleanup failed", e)
                }
            }
        }
        // Keep the telephony layer's options in step with the user's settings.
        appScope.launch {
            settings.settings.collect { current ->
                telephony.options.deliveryReports = current.deliveryReports
                telephony.options.autoDownloadMms = current.autoDownloadMms
            }
        }
    }

    /** The spam lists for the categorizer; a list that cannot be read never stops a message. */
    private fun spamFilter(): SpamFilter = try {
        data.spam.filter()
    } catch (e: Exception) {
        Log.w("EssageApp", "Spam lists unavailable", e)
        SpamFilter.EMPTY
    }
}

val Context.essageApp: EssageApp get() = applicationContext as EssageApp
