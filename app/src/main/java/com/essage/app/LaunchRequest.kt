package com.essage.app

import android.content.Intent
import com.essage.app.notifications.Notifier
import com.essage.app.util.SmsUri

/** Where an incoming Intent wants us to go. */
sealed interface LaunchRequest {
    /** A notification tap. */
    data class OpenThread(val threadId: Long) : LaunchRequest

    /** SENDTO/VIEW sms: links and text shared from other apps. Empty [addresses] = pick one. */
    data class Compose(val addresses: List<String>, val body: String?) : LaunchRequest

    companion object {
        private val smsSchemes = setOf("sms", "smsto", "mms", "mmsto")

        fun from(intent: Intent?): LaunchRequest? {
            if (intent == null) return null
            val threadId = intent.getLongExtra(Notifier.EXTRA_THREAD_ID, -1L)
            if (threadId >= 0) return OpenThread(threadId)

            return when (intent.action) {
                Intent.ACTION_SENDTO, Intent.ACTION_VIEW -> {
                    val data = intent.data ?: return null
                    val scheme = data.scheme?.lowercase() ?: return null
                    if (scheme !in smsSchemes) return null
                    val target = SmsUri.parse(data.encodedSchemeSpecificPart)
                    val body = intent.getStringExtra("sms_body")
                        ?: intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
                        ?: target.body
                    Compose(target.addresses, body)
                }
                Intent.ACTION_SEND -> {
                    val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString() ?: return null
                    Compose(emptyList(), text)
                }
                else -> null
            }
        }
    }
}
