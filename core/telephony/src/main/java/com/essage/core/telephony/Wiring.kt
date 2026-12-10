package com.essage.core.telephony

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Housekeeping at startup; a failure there is logged, never fatal. */
private val startupScope = CoroutineScope(
    SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e -> Log.w(TAG, "Telephony startup task failed", e) },
)

/** Builds the provider-backed implementations behind [Telephony]. */
internal fun createTelephony(context: Context): Telephony {
    val contacts = ContactLookup(context)
    val options = TelephonyOptions()
    val sims = SubscriptionSimCards(context)
    val outbox = Outbox(context) { SmsStatusReceiver.tracker(context) }
    val transport = MmsTransport(
        context, MmsStore(context, sims), options, sims,
        onHandedOff = outbox::changed,
        onSendFailed = { outbox.reportNotSent(it, isMms = true) },
        onSendSucceeded = { outbox.reportSent(it, isMms = true) },
    )
    val sender = SmsManagerSender(context, options, sims, outbox)
    outbox.resend = sender::handOff
    val telephony = Telephony(
        repository = ProviderMessagesRepository(context, contacts),
        sender = sender,
        // A text coming in means there is service again: anything waiting for it can go.
        incoming = ProviderIncomingSmsProcessor(context, onReceived = outbox::serviceBack),
        role = RoleManagerDefaultSmsRole(context),
        mms = transport,
        incomingMms = transport,
        sims = sims,
        options = options,
        transport = transport,
        outbox = outbox,
    )
    // A download the system never reports back on is reported like a failed one.
    transport.onDownloadGaveUp = { waiting -> telephony.waitingListener?.onWaiting(waiting) }
    // Leftover PDU files from results that never came back; outgoing messages that timed out,
    // or wait for service, while the app was not running. Off the main thread.
    startupScope.launch {
        MmsFiles.prune(context)
        outbox.check()
    }
    return telephony
}
