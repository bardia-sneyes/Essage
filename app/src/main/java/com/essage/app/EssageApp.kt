package com.essage.app

import com.essage.app.util.AppText
import com.essage.app.linkpreview.LinkPreviews
import android.Manifest
import android.app.Application
import android.content.Context
import android.util.Log
import android.content.pm.PackageManager
import com.essage.app.inbox.InboxSnapshot
import com.essage.app.inbox.InboxSource
import java.io.File
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.essage.app.lock.AppLock
import com.essage.app.widget.EssageWidget
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import com.essage.app.settings.NotificationPreview
import kotlinx.coroutines.flow.filterNotNull
import com.essage.app.notifications.Notifier
import com.essage.app.cleanup.MessageCleanup
import com.essage.app.otp.CodeCleanup
import com.essage.app.settings.CodeAutoDelete
import com.essage.app.settings.OldMessagesAutoDelete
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
import com.essage.core.telephony.WaitingMmsListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Process-wide singletons, wired by hand. */
@OptIn(kotlinx.coroutines.FlowPreview::class)
class EssageApp : Application() {
    val telephony: Telephony by lazy { Telephony.create(this) }
    val settings: SettingsStore by lazy { SettingsStore(this) }
    val notifier: Notifier by lazy { Notifier(this) { settings.current.notificationPreview } }
    val incomingHandler: IncomingMessageHandler by lazy { IncomingMessageHandler(this) }

    /** Cards under links in threads (Settings > Messages > Link previews). */
    val linkPreviews: LinkPreviews by lazy { LinkPreviews(this, { settings.current.linkPreviews }, appScope) }

    /** Fingerprint, face or screen lock in front of Essage (Settings > Privacy). */
    val lock: AppLock by lazy { AppLock({ settings.current }) }

    /** Pins, archive, mutes, blocked senders, scheduled messages and backup. */
    val data: EssageData by lazy {
        // The spam options are in place before the first message is judged.
        EssageData.create(this).also { it.spam.setOptions(settings.current.spamOptions) }
    }

    /**
     * The inbox, kept for the whole process and saved between runs, so no screen waits for it
     * after the first start. Started by the first screen (not by a receiver waking the process).
     */
    val inbox: InboxSource by lazy {
        InboxSource(
            repository = telephony.repository,
            prefs = data.conversations,
            spam = data.spam,
            otpRules = data.otpRules,
            hideCodes = settings.settings.map { it.otpHideFromInbox },
            drafts = data.drafts,
            scope = appScope,
            snapshot = InboxSnapshot(File(noBackupFilesDir, "inbox.json")),
            canRead = ::canReadMessages,
            canReadContacts = { granted(Manifest.permission.READ_CONTACTS) },
        ).also { source ->
            // The widget follows the inbox: read, new, deleted or moved threads.
            appScope.launch {
                source.lists.filterNotNull().debounce(WIDGET_DEBOUNCE_MILLIS).collect { EssageWidget.refresh(this@EssageApp) }
            }
        }
    }

    /** Essage may read the message store (it is the SMS app, or was granted READ_SMS). */
    fun canReadMessages(): Boolean = granted(Manifest.permission.READ_SMS)

    private fun granted(permission: String): Boolean = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    /** Runs export / import outside any screen so leaving Settings doesn't cancel them. */
    val backup: BackupController by lazy { BackupController(data.backup, appScope) }

    @Volatile private var inForeground = false

    /** For work that must outlive a screen, e.g. a receiver's goAsync() job. */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        AppText.install(this)
        notifier.createChannels()
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    lock.onForeground()
                    inForeground = true
                    sweepSpam()
                }

                override fun onStop(owner: LifecycleOwner) {
                    lock.onBackground()
                    inForeground = false
                }
            },
        )
        appScope.launch {
            settings.settings.map { it.appLock }.distinctUntilChanged().collect { lock.onSettingChanged(it) }
        }
        // The widget masks itself with the app lock or hidden previews: redraw when they change.
        appScope.launch {
            settings.settings
                .map { it.appLock || it.notificationPreview == NotificationPreview.Hide }
                .distinctUntilChanged()
                .drop(1)
                .collect { EssageWidget.refresh(this@EssageApp) }
        }
        // Agent chat was removed: clear what it left on phones that had it.
        appScope.launch(Dispatchers.IO) { RemovedAgentData.clear(this@EssageApp) }
        // Every categorizer call (inbox, notifications, replies) sees the user's spam lists.
        Intelligence.install(MessageIntelligence(categorizer = SpamAwareCategorizer(RuleCategorizer(), ::spamFilter)))
        telephony.incomingListener = IncomingListener { message -> incomingHandler.handle(message) }
        // A failed MMS download is offered as a tap-to-download notification.
        telephony.waitingListener = WaitingMmsListener { mms -> incomingHandler.handleWaitingMms(mms) }
        // Creating the data layer re-arms scheduled messages and sends anything overdue.
        appScope.launch { data }
        // Auto-delete old codes and old messages: re-arm the alarm and sweep once at start and
        // whenever either setting changes. Not in the first seconds: a text with a code often
        // starts the process, and its popup shouldn't wait behind a database sweep.
        appScope.launch {
            kotlinx.coroutines.delay(STARTUP_SWEEP_DELAY_MILLIS)
            settings.settings.map { it.otpAutoDelete to it.oldMessagesAutoDelete }.distinctUntilChanged().collect { (codes, old) ->
                CodeCleanup.schedule(this@EssageApp, enabled = codes != CodeAutoDelete.Off || old != OldMessagesAutoDelete.Off)
                try {
                    CodeCleanup.run(this@EssageApp)
                } catch (e: Exception) {
                    Log.w("EssageApp", "Code cleanup failed", e)
                }
            }
        }
        // "Hide each message" and "Check saved contacts" apply at once.
        appScope.launch {
            settings.settings.map { it.spamOptions }.distinctUntilChanged().collect { data.spam.setOptions(it) }
        }
        // A new "Delete spam" age applies at once (the sweep also runs each time Essage opens).
        appScope.launch {
            settings.settings.map { it.spamAutoDelete }.distinctUntilChanged().collect { if (inForeground) sweepSpam() }
        }
        // Keep the telephony layer's options in step with the user's settings. Set once here, not
        // only in the coroutine: a receiver can start the process and run before it gets a turn,
        // and the defaults download MMS.
        applyTelephonyOptions(settings.current)
        appScope.launch {
            settings.settings.collect { current -> applyTelephonyOptions(current) }
        }
    }

    private fun applyTelephonyOptions(current: com.essage.app.settings.AppSettings) {
        telephony.options.deliveryReports = current.deliveryReports
        telephony.options.autoDownloadMms = current.autoDownloadMms
    }

    /** Deletes old spam, on screen only: it needs the sorted inbox, which a receiver never starts. */
    private fun sweepSpam() {
        appScope.launch {
            try {
                MessageCleanup.deleteSpam(this@EssageApp)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Log.w("EssageApp", "Spam cleanup failed", e)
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

/** How long after the process starts the first auto-delete sweep waits. */
private const val STARTUP_SWEEP_DELAY_MILLIS = 10_000L

/** A burst of inbox changes redraws the widget once. */
private const val WIDGET_DEBOUNCE_MILLIS = 1_500L
