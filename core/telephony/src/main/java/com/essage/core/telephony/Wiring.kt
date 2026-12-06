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
    val transport = MmsTransport(context, MmsStore(context, sims), options, sims)
    val telephony = Telephony(
        repository = ProviderMessagesRepository(context, contacts),
        sender = SmsManagerSender(context, options, sims),
        incoming = ProviderIncomingSmsProcessor(context),
        role = RoleManagerDefaultSmsRole(context),
        mms = transport,
        incomingMms = transport,
        sims = sims,
        options = options,
        transport = transport,
    )
    // A download the system never reports back on is reported like a failed one.
    transport.onDownloadGaveUp = { waiting -> telephony.waitingListener?.onWaiting(waiting) }
    // Leftover PDU files from results that never came back, and stuck outbox rows; off the main thread.
    startupScope.launch {
        MmsFiles.prune(context)
        StuckOutbox.sweep(context)
    }
    return telephony
}
