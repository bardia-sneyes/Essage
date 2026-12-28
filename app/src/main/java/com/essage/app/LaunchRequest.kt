package com.essage.app

import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat
import com.essage.app.notifications.ConversationIds
import com.essage.app.notifications.Notifier
import com.essage.app.util.SmsUri
import com.essage.core.telephony.OutgoingAttachment

/** Where an incoming Intent wants us to go. */
sealed interface LaunchRequest {
    /** A notification tap. */
    data class OpenThread(val threadId: Long) : LaunchRequest

    /**
     * Text or pictures shared straight to one conversation (a Direct Share target of the system
     * share sheet): that thread's composer opens with them.
     */
    data class ShareToThread(
        val threadId: Long,
        val body: String?,
        val attachments: List<OutgoingAttachment> = emptyList(),
    ) : LaunchRequest

    /**
     * SENDTO/VIEW sms: links, and text or pictures shared from other apps.
     * Empty [addresses] = pick one.
     */
    data class Compose(
        val addresses: List<String>,
        val body: String?,
        val attachments: List<OutgoingAttachment> = emptyList(),
    ) : LaunchRequest

    /** The app icon's "Discounts" shortcut. */
    data object Discounts : LaunchRequest

    /** "Review" on the card about payments made while the phone was locked. */
    data object MoneyReview : LaunchRequest

    /** The app icon's "Financials" shortcut. */
    data object Financials : LaunchRequest

    /** "More" or "Split" on a bank's card: the label editor for the movement [key]. */
    data class MoneyEdit(val key: String) : LaunchRequest

    companion object {
        /** Named in res/xml/shortcuts.xml. */
        const val ACTION_DISCOUNTS = "com.essage.action.DISCOUNTS"

        const val ACTION_MONEY_REVIEW = "com.essage.action.MONEY_REVIEW"

        /** Named in res/xml/shortcuts.xml. */
        const val ACTION_FINANCIALS = "com.essage.action.FINANCIALS"

        const val ACTION_MONEY_EDIT = "com.essage.action.MONEY_EDIT"
        const val EXTRA_MOVEMENT = "com.essage.extra.MOVEMENT"

        private val smsSchemes = setOf("sms", "smsto", "mms", "mmsto")

        /**
         * [typeOf] resolves a shared URI's real MIME type (the content resolver's getType).
         * [ownPackage] is Essage's package: URIs from its own providers are never accepted.
         */
        fun from(intent: Intent?, ownPackage: String? = null, typeOf: (Uri) -> String? = { null }): LaunchRequest? {
            if (intent == null) return null
            if (isOpenThread(intent)) {
                val threadId = intent.getLongExtra(Notifier.EXTRA_THREAD_ID, -1L)
                if (threadId >= 0) return OpenThread(threadId)
            }

            val share = shared(intent, ownPackage, typeOf)
            if (share != null) {
                // A Direct Share target names its conversation by shortcut id.
                val threadId = intent.getStringExtra(Intent.EXTRA_SHORTCUT_ID)?.let(ConversationIds::threadIdOfShortcut)
                return if (threadId != null) ShareToThread(threadId, share.body, share.attachments) else share
            }

            return when (intent.action) {
                ACTION_DISCOUNTS -> Discounts
                ACTION_MONEY_REVIEW -> MoneyReview
                ACTION_FINANCIALS -> Financials
                ACTION_MONEY_EDIT -> intent.getStringExtra(EXTRA_MOVEMENT)?.let(::MoneyEdit) ?: Financials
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
                else -> null
            }
        }

        /**
         * The thread-open extra is honoured only on the actions Essage's own senders use: its
         * notifications and widget ([Notifier.ACTION_OPEN_THREAD]) and its conversation shortcuts
         * (a data-less VIEW). Any other app can start this exported activity with any extras.
         */
        private fun isOpenThread(intent: Intent): Boolean =
            intent.action == Notifier.ACTION_OPEN_THREAD || (intent.action == Intent.ACTION_VIEW && intent.data == null)

        /** What a SEND or SEND_MULTIPLE intent shares, or null when it isn't one or carries nothing usable. */
        private fun shared(intent: Intent, ownPackage: String?, typeOf: (Uri) -> String?): Compose? = when (intent.action) {
            Intent.ACTION_SEND -> {
                val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
                val stream = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                val media = listOfNotNull(stream).toAttachments(intent.type, ownPackage, typeOf)
                if (text == null && media.isEmpty()) null else Compose(emptyList(), text, media)
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val streams = IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                val media = streams.orEmpty().toAttachments(intent.type, ownPackage, typeOf)
                if (media.isEmpty()) null else Compose(emptyList(), intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString(), media)
            }
            else -> null
        }

        /** Keeps pictures and videos only; MMS can't carry what the share sheet calls a file. */
        private fun List<Uri>.toAttachments(
            intentType: String?,
            ownPackage: String?,
            typeOf: (Uri) -> String?,
        ): List<OutgoingAttachment> =
            mapNotNull { uri ->
                // Checked before anything reads the URI: Essage would open it with its own access.
                if (!isShareable(uri.scheme, uri.authority, ownPackage)) return@mapNotNull null
                val type = mediaType(typeOf(uri), intentType) ?: return@mapNotNull null
                OutgoingAttachment(uri, type)
            }

        /**
         * Only another app's content:// URI is safe to read for a share. file:// paths and
         * Essage's own providers would hand over private files the sender could never open.
         */
        internal fun isShareable(scheme: String?, authority: String?, ownPackage: String?): Boolean {
            if (!"content".equals(scheme, ignoreCase = true)) return false
            // "user@authority" is a cross-user form of the same provider.
            val host = authority?.substringAfterLast('@')?.lowercase()?.takeIf { it.isNotEmpty() } ?: return false
            val own = ownPackage?.lowercase() ?: return true
            return host != own && !host.startsWith("$own.")
        }

        /**
         * The concrete type of one shared item: the resolver's answer, else the Intent's own type,
         * guessing a common format when all we know is the family (a wildcard image or video type).
         */
        internal fun mediaType(resolved: String?, intentType: String?): String? {
            val candidates = listOfNotNull(resolved, intentType).map { it.lowercase() }
            candidates.firstOrNull { isMedia(it) && !it.endsWith("/*") }?.let { return it }
            return when {
                candidates.any { it.startsWith("video/") } -> "video/mp4"
                candidates.any { it.startsWith("image/") } -> "image/jpeg"
                else -> null
            }
        }

        private fun isMedia(type: String) = type.startsWith("image/") || type.startsWith("video/")
    }
}
