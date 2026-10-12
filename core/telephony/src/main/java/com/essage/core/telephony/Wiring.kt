package com.essage.core.telephony

import android.content.Context

/** Builds the provider-backed implementations behind [Telephony]. */
internal fun createTelephony(context: Context): Telephony {
    val contacts = ContactLookup(context)
    val options = TelephonyOptions()
    val sims = SubscriptionSimCards(context)
    val transport = MmsTransport(context, MmsStore(context, sims), options, sims)
    // Leftover PDU files from results that never came back; off the main thread.
    Thread({
        MmsFiles.prune(context)
        StuckOutbox.sweep(context)
    }, "telephony-startup").start()
    return Telephony(
        repository = ProviderMessagesRepository(context, contacts),
        sender = SmsManagerSender(context, options),
        incoming = ProviderIncomingSmsProcessor(context),
        role = RoleManagerDefaultSmsRole(context),
        mms = transport,
        incomingMms = transport,
        sims = sims,
        options = options,
        transport = transport,
    )
}
