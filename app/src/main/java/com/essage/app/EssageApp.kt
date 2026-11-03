package com.essage.app

import com.essage.app.util.AppText
import com.essage.app.linkpreview.LinkPreviews
import android.Manifest
import android.app.Application
import android.content.Context
import android.util.Log
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import com.essage.app.inbox.InboxSnapshot
import com.essage.app.inbox.InboxSource
import java.io.File
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.essage.app.agents.ActiveAgentChat
import com.essage.app.agents.AgentLinkService
import com.essage.app.agents.AgentNotifier
import com.essage.app.lock.AppLock
import com.essage.app.widget.EssageWidget
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filterNotNull
import com.essage.app.notifications.Notifier
import com.essage.core.agents.Agent
import com.essage.core.agents.AgentEvents
import com.essage.core.agents.AgentHub
import com.essage.core.agents.AgentMessage
import com.essage.core.agents.AgentStore
import com.essage.core.agents.KeystoreSecretBox
import com.essage.core.agents.server.ComputerLinks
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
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

    /** Your agents (Settings > Agents) and their chats. */
    val agentStore: AgentStore by lazy { AgentStore(this, KeystoreSecretBox()) }
    val agentNotifier: AgentNotifier by lazy { AgentNotifier(this) }

    /** Debug builds may also reach agents (and computers) on this machine or the emulator's host, for testing. */
    val agentsAllowLocal: Boolean by lazy { applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0 }

    /** SSH links to the computers agents were set up on, kept while their agents are in use. */
    val computerLinks: ComputerLinks by lazy { ComputerLinks(agentStore, allowLocal = agentsAllowLocal) }

    val agents: AgentHub by lazy {
        AgentHub(agentStore, appScope, allowLocal = agentsAllowLocal, computers = computerLinks).also { hub ->
            hub.events = object : AgentEvents {
                override fun onReply(agent: Agent, message: AgentMessage) {
                    if (ActiveAgentChat.isShowing(agent.id)) agentStore.markRead(agent.id) else agentNotifier.onReply(agent, message)
                }

                override fun onPermission(agent: Agent, message: AgentMessage) = agentNotifier.onPermission(agent, message)
            }
        }
    }

    @Volatile private var inForeground = false

    /** For work that must outlive a screen, e.g. a receiver's goAsync() job. */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        AppText.install(this)
        notifier.createChannels()
        agentNotifier.createChannels()
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    lock.onForeground()
                    inForeground = true
                    sweepSpam()
                    syncAgentListening()
                    appScope.launch { syncAgentService() }
                }

                override fun onStop(owner: LifecycleOwner) {
                    lock.onBackground()
                    inForeground = false
                    syncAgentListening()
                }
            },
        )
        appScope.launch {
            settings.settings.map { it.appLock }.distinctUntilChanged().collect { lock.onSettingChanged(it) }
        }
        // Turning "Stay connected" on or off, or adding the first Claude Code agent, takes effect at once.
        appScope.launch {
            settings.settings.map { it.agentsInBackground }.distinctUntilChanged().collect { syncAgentService() }
        }
        // Every categorizer call (inbox, notifications, replies) sees the user's spam lists.
        Intelligence.install(MessageIntelligence(categorizer = SpamAwareCategorizer(RuleCategorizer(), ::spamFilter)))
        telephony.incomingListener = IncomingListener { message -> incomingHandler.handle(message) }
        // Creating the data layer re-arms scheduled messages and sends anything overdue.
        appScope.launch { data }
        // Auto-delete old codes and old messages: re-arm the alarm and sweep once at start and
        // whenever either setting changes.
        appScope.launch {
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
        // Keep the telephony layer's options in step with the user's settings.
        appScope.launch {
            settings.settings.collect { current ->
                telephony.options.deliveryReports = current.deliveryReports
                telephony.options.autoDownloadMms = current.autoDownloadMms
            }
        }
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

    /** Claude Code event streams stay open while Essage is on screen, or in the background if asked. */
    fun syncAgentListening() {
        agents.setListening(inForeground || AgentLinkService.running)
    }

    /** Starts or stops the background connection to match the setting (only possible in the foreground). */
    suspend fun syncAgentService() {
        val wanted = settings.settings.first().agentsInBackground
        val live = try {
            kotlinx.coroutines.withContext(Dispatchers.IO) { agentStore.readAgents().count { !it.kind.isRequestResponse } }
        } catch (e: Exception) {
            0
        }
        if (wanted && live > 0) {
            if (inForeground) AgentLinkService.start(this, live)
        } else {
            AgentLinkService.stop(this)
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

/** A burst of inbox changes redraws the widget once. */
private const val WIDGET_DEBOUNCE_MILLIS = 1_500L
