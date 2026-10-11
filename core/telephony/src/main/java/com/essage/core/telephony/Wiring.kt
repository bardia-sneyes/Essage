package com.essage.core.telephony

import android.content.Context

/** Builds the provider-backed implementations behind [Telephony]. */
internal fun createTelephony(context: Context): Telephony {
    val contacts = ContactLookup(context)
    return Telephony(
        repository = ProviderMessagesRepository(context, contacts),
        sender = SmsManagerSender(context),
        incoming = ProviderIncomingSmsProcessor(context),
        role = RoleManagerDefaultSmsRole(context),
    )
}
