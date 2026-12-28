package com.essage.app

import com.essage.app.util.AppText
import com.essage.app.linkpreview.LinkPreviews
import android.Manifest
import android.app.Application
import android.content.Context
import android.util.Log
import android.content.pm.PackageManager
import android.content.res.Configuration
import com.essage.app.bank.BankCards
import com.essage.app.bank.OvernightDeposits
import com.essage.app.brands.Brands
import com.essage.app.brands.ListedBrand
import com.essage.app.discounts.Discounts
import com.essage.app.discounts.ShopNames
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
import com.essage.app.update.Updates
import com.essage.app.settings.NotificationPreview
import kotlinx.coroutines.flow.filterNotNull
import com.essage.app.money.Money
import com.essage.app.notifications.Notifier
import com.essage.app.cleanup.MessageCleanup
import com.essage.app.otp.CodeCleanup
import com.essage.app.settings.CodeAutoDelete
import com.essage.app.settings.OldMessagesAutoDelete
import com.essage.app.receiver.IncomingMessageHandler
import com.essage.app.settings.BackupController
import com.essage.app.settings.SettingsStore
import com.essage.core.data.EssageData
import com.essage.core.intelligence.AdsFilter
import com.essage.core.intelligence.Bank
import com.essage.core.intelligence.Intelligence
import com.essage.core.intelligence.MessageIntelligence
import com.essage.core.intelligence.PurposeModel
import com.essage.core.intelligence.RuleCategorizer
import com.essage.core.intelligence.SpamAwareCategorizer
import com.essage.core.intelligence.SpamFilter
import com.essage.core.telephony.IncomingListener
import com.essage.core.telephony.SendResultListener
import com.essage.core.telephony.SentMessage
import com.essage.core.telephony.Telephony
import com.essage.core.telephony.WaitingMmsListener
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Process-wide singletons, wired by hand. */
@OptIn(kotlinx.coroutines.FlowPreview::class)
class EssageApp : Application() {
    val telephony: Telephony by lazy { Telephony.create(this).also { it.repository.useBrands(brands::find) } }
    val settings: SettingsStore by lazy { SettingsStore(this) }
    val notifier: Notifier by lazy { Notifier(this, hideOnLockScreen = { settings.current.bankCards && Bank.of(it) != null }) { settings.current.notificationPreview } }
    /** Payments, withdrawals and deposits as popups (Settings > Codes > Bank cards). */
    val bankCards: BankCards by lazy { BankCards(this) }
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
            snapshot = InboxSnapshot(File(noBackupFilesDir, "inbox.json"), brands::find),
            canRead = ::canReadMessages,
            canReadContacts = { granted(Manifest.permission.READ_CONTACTS) },
        ).also { source ->
            // The widget follows the inbox: read, new, deleted or moved threads.
            appScope.launch {
                source.lists.filterNotNull().debounce(WIDGET_DEBOUNCE_MILLIS).collectGuarded("Widget follows inbox") { EssageWidget.refresh(this@EssageApp) }
            }
        }
    }

    /** Essage may read the message store (it is the SMS app, or was granted READ_SMS). */
    fun canReadMessages(): Boolean = granted(Manifest.permission.READ_SMS)

    private fun granted(permission: String): Boolean = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    /** Runs export / import outside any screen so leaving Settings doesn't cancel them. */
    val backup: BackupController by lazy { BackupController(data.backup, appScope) }

    /** Checks GitHub for a newer Essage and installs it (Settings > About). */
    val updates: Updates by lazy { Updates(this, appScope) }

    /** Names and logos for businesses that text from a number (Settings > Messages), off unless turned on. */
    val brands: Brands by lazy {
        Brands(
            context = this,
            scope = appScope,
            enabled = { settings.current.businessNames },
            persian = { resources.configuration.locales[0].language == "fa" },
            onChange = ::onBrandsChanged,
        )
    }

    /** Discount codes found in the texts, hidden ads included (the app icon's "Discounts" shortcut). */
    val discounts: Discounts by lazy {
        Discounts(
            repository = telephony.repository,
            names = object : ShopNames {
                override fun listed() = brands.listed()
                override fun shown(brand: ListedBrand) = brands.shown(brand)
                override val revision = brands.ui.map { it.revision }
            },
            isBlocked = data.blocking::isBlocked,
            codeRule = { data.otpRules.current().ruleFor(it) },
            prefs = getSharedPreferences(Discounts.PREFS, MODE_PRIVATE),
            canRead = ::canReadMessages,
        )
    }

    /** The bank texts as a money book, and the user's labels (Settings > Money). */
    val money: Money by lazy {
        Money(
            repository = telephony.repository,
            store = { data.money },
            settings = settings.settings,
            face = bankCards::face,
            prefs = getSharedPreferences(Money.PREFS, MODE_PRIVATE),
            canRead = ::canReadMessages,
            brandNames = { brand -> brands.listed().firstOrNull { it.id == brand.id }?.let { listOf(it.en, it.fa) } ?: listOf(brand.name) },
        )
    }

    /** Rows, open threads and the widget read names again; shortcuts carry theirs, so they are rewritten. */
    private fun onBrandsChanged() {
        telephony.repository.onBrandsChanged()
        appScope.launch(Dispatchers.IO) {
            try {
                notifier.conversations.refreshNames { threadId ->
                    val conversation = telephony.repository.conversation(threadId)
                    conversation?.copy(customTitle = data.conversations.nameOf(threadId))
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w("EssageApp", "Could not rename shortcuts", e)
            }
        }
    }

    @Volatile private var inForeground = false

    /** For work that must outlive a screen, e.g. a receiver's goAsync() job. */
    val appScope: CoroutineScope = CoroutineScope(
        // A failure nobody caught is logged, not thrown at the process: one broken job never takes the app down.
        SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e -> Log.e("EssageApp", "A background job failed", e) },
    )

    override fun onCreate() {
        super.onCreate()
        AppText.install(this)
        language = resources.configuration.locales[0].language
        createChannelsIfStale()
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    lock.onForeground()
                    inForeground = true
                    sweepSpam()
                    // At most about once a week, and only a plain request for the latest release.
                    updates.maybeCheckInBackground(settings.current.autoUpdateCheck)
                    brands.maybeCheckInBackground()
                }

                override fun onStop(owner: LifecycleOwner) {
                    lock.onBackground()
                    inForeground = false
                }
            },
        )
        appScope.launch {
            settings.settings.map { it.appLock }.distinctUntilChanged().collectGuarded("App lock setting") { lock.onSettingChanged(it) }
        }
        appScope.launch {
            settings.settings.map { it.businessNames }.distinctUntilChanged().drop(1).collectGuarded("Business names setting") { brands.onEnabledChanged() }
        }
        // The widget masks itself with the app lock or hidden previews: redraw when they change.
        appScope.launch {
            settings.settings
                .map { it.appLock || it.notificationPreview == NotificationPreview.Hide }
                .distinctUntilChanged()
                .drop(1)
                .collectGuarded("Widget refresh") { EssageWidget.refresh(this@EssageApp) }
        }
        // Agent chat was removed: clear what it left on phones that had it, once, and not in the
        // first seconds while the first screen is being drawn.
        appScope.launch(Dispatchers.IO) {
            if (RemovedAgentData.isDone(this@EssageApp)) return@launch
            kotlinx.coroutines.delay(STARTUP_SWEEP_DELAY_MILLIS)
            RemovedAgentData.clear(this@EssageApp)
        }
        // Every categorizer call (inbox, notifications, replies) sees the user's spam lists.
        Intelligence.install(MessageIntelligence(categorizer = SpamAwareCategorizer(RuleCategorizer(), ::spamFilter)))
        telephony.incomingListener = IncomingListener { message -> incomingHandler.handle(message) }
        // A failed MMS download is offered as a tap-to-download notification.
        telephony.waitingListener = WaitingMmsListener { mms -> incomingHandler.handleWaitingMms(mms) }
        // A message that fails after the user left it (no answer, no service for too long) notifies;
        // the card goes once it (or its retry) is sent.
        telephony.sendResultListener = object : SendResultListener {
            override suspend fun onNotSent(message: SentMessage) = incomingHandler.handleNotSent(message)
            override suspend fun onSent(message: SentMessage) = incomingHandler.handleSent(message)
        }
        // A deposit from last night may still wait for the first unlock.
        appScope.launch(Dispatchers.IO) { OvernightDeposits.resume(this@EssageApp) }
        // Creating the data layer re-arms scheduled messages and sends anything overdue.
        appScope.launch { data }
        // Auto-delete old codes and old messages: re-arm the alarm and sweep once at start and
        // whenever either setting changes. Not in the first seconds: a text with a code often
        // starts the process, and its popup shouldn't wait behind a database sweep.
        appScope.launch {
            kotlinx.coroutines.delay(STARTUP_SWEEP_DELAY_MILLIS)
            settings.settings.map { it.otpAutoDelete to it.oldMessagesAutoDelete }.distinctUntilChanged().collectGuarded("Code cleanup") { (codes, old) ->
                CodeCleanup.schedule(this@EssageApp, enabled = codes != CodeAutoDelete.Off || old != OldMessagesAutoDelete.Off)
                CodeCleanup.run(this@EssageApp)
            }
        }
        // "Hide each message", "Check saved contacts" and the ad filter apply at once. With the ad
        // filter on, its model is read off the main thread now rather than by the first text judged.
        appScope.launch {
            settings.settings.map { it.spamOptions }.distinctUntilChanged().collectGuarded("Spam options") {
                data.spam.setOptions(it)
                if (it.ads != AdsFilter.Off) withContext(Dispatchers.IO) { PurposeModel.bundled }
            }
        }
        // A new "Delete spam" age applies at once (the sweep also runs each time Essage opens).
        appScope.launch {
            settings.settings.map { it.spamAutoDelete }.distinctUntilChanged().collectGuarded("Spam auto-delete setting") { if (inForeground) sweepSpam() }
        }
        // Keep the telephony layer's options in step with the user's settings. Set once here, not
        // only in the coroutine: a receiver can start the process and run before it gets a turn,
        // and the defaults download MMS.
        applyTelephonyOptions(settings.current)
        appScope.launch {
            settings.settings.collectGuarded("Telephony options") { current -> applyTelephonyOptions(current) }
        }
    }

    private var language: String? = null

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val now = newConfig.locales[0].language
        if (language != null && language != now) brands.onLanguageChanged()
        language = now
    }

    /**
     * Creates the notification channels when this build or language has not created them yet.
     * Their names are translated and their ids can change with an update, so either one counts;
     * on every other start nothing is asked of the system. Before any notification can be posted,
     * so it stays in [onCreate] rather than waiting for the first frame.
     */
    private fun createChannelsIfStale() {
        val version = try {
            packageManager.getPackageInfo(packageName, 0).longVersionCode
        } catch (e: PackageManager.NameNotFoundException) {
            -1L
        }
        val stamp = "$version/${resources.configuration.locales.toLanguageTags()}"
        val flags = getSharedPreferences(STARTUP_FLAGS, MODE_PRIVATE)
        if (flags.getString(CHANNELS_STAMP, null) == stamp) return
        notifier.createChannels()
        flags.edit().putString(CHANNELS_STAMP, stamp).apply()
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

/** Small start-up facts kept between runs: when the channels were last created, what was cleaned. */
internal const val STARTUP_FLAGS = "startup_flags"
private const val CHANNELS_STAMP = "channels_stamp"

/**
 * Runs [action] for each value; a value it fails on is logged and skipped, so one bad value (or a
 * provider that throws) doesn't end the collector for the rest of the process.
 */
private suspend fun <T> Flow<T>.collectGuarded(what: String, action: suspend (T) -> Unit) {
    collect { value ->
        try {
            action(value)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("EssageApp", "$what failed", e)
        }
    }
}

/** How long after the process starts the first auto-delete sweep waits. */
private const val STARTUP_SWEEP_DELAY_MILLIS = 10_000L

/** A burst of inbox changes redraws the widget once. */
private const val WIDGET_DEBOUNCE_MILLIS = 1_500L
