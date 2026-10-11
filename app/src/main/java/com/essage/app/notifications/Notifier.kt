package com.essage.app.notifications

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import com.essage.app.MainActivity
import com.essage.app.R
import com.essage.core.telephony.IncomingSms
import com.essage.core.telephony.Recipient

/** Builds and posts every notification Essage shows. Safe to call from any thread. */
class Notifier(private val context: Context) {
    private val manager = NotificationManagerCompat.from(context)
    private val me: Person = Person.Builder().setName("You").setKey("self").build()

    fun createChannels() {
        val messages = NotificationChannelCompat.Builder(CHANNEL_MESSAGES, NotificationManagerCompat.IMPORTANCE_HIGH)
            .setName("Messages")
            .setDescription("New texts")
            .build()
        val codes = NotificationChannelCompat.Builder(CHANNEL_CODES, NotificationManagerCompat.IMPORTANCE_HIGH)
            .setName("One-time codes")
            .setDescription("Verification codes, with a Copy button")
            .build()
        manager.createNotificationChannelsCompat(listOf(messages, codes))
    }

    fun canPost(): Boolean {
        if (!manager.areNotificationsEnabled()) return false
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    /** Adds [sms] to its thread's MessagingStyle notification, creating it if needed. */
    fun showMessage(sms: IncomingSms, sender: Recipient) {
        val person = Person.Builder().setName(sender.label).setKey(sms.address).build()
        val style = existingStyle(sms.threadId) ?: NotificationCompat.MessagingStyle(me)
        style.addMessage(previewText(sms), sms.dateMillis, person)
        post(TAG_THREAD, sms.threadId.toInt(), buildThread(sms.threadId, sms.address, sender.label, style, alert = true))
    }

    private fun previewText(sms: IncomingSms): String = when {
        sms.attachmentCount == 0 -> sms.body
        sms.body.isBlank() -> if (sms.attachmentCount == 1) "Attachment" else "${sms.attachmentCount} attachments"
        else -> "${sms.body} (+${sms.attachmentCount})"
    }

    /** After a quick reply: shows the sent text in the thread notification and stops the spinner. */
    fun showReply(threadId: Long, address: String, label: String, body: String, failed: Boolean) {
        val style = existingStyle(threadId) ?: return
        val text = if (failed) "Not sent: $body" else body
        style.addMessage(text, System.currentTimeMillis(), null as Person?)
        post(TAG_THREAD, threadId.toInt(), buildThread(threadId, address, label, style, alert = false))
    }

    /**
     * Heads-up card for a one-time code: "<code> · <sender>" with a Copy action.
     * [silent] when the overlay already announced it.
     */
    fun showCode(sms: IncomingSms, sender: Recipient, code: String, silent: Boolean, hideOnLockScreen: Boolean) {
        val id = sms.messageId.toInt()
        val builder = NotificationCompat.Builder(context, CHANNEL_CODES)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("$code · ${sender.label}")
            .setContentText(sms.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(sms.body))
            .setWhen(sms.dateMillis)
            .setShowWhen(true)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setSilent(silent)
            .setOnlyAlertOnce(true)
            .setTimeoutAfter(CODE_TIMEOUT_MS)
            .setContentIntent(openThread(sms.threadId))
            .addAction(
                NotificationCompat.Action.Builder(R.drawable.ic_notification, "Copy", copyCode(code, sms))
                    .setShowsUserInterface(false)
                    .build(),
            )
            .addAction(
                NotificationCompat.Action.Builder(R.drawable.ic_notification, "Mark read", markRead(sms.threadId, TAG_CODE, id))
                    .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
                    .setShowsUserInterface(false)
                    .build(),
            )
        if (hideOnLockScreen) {
            val publicVersion = NotificationCompat.Builder(context, CHANNEL_CODES)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("Code from ${sender.label}")
                .setContentText("Unlock to see it")
                .build()
            builder.setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(publicVersion)
        } else {
            builder.setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        }
        post(TAG_CODE, id, builder.build())
    }

    fun cancelThread(threadId: Long) {
        manager.cancel(TAG_THREAD, threadId.toInt())
    }

    fun cancel(tag: String, id: Int) {
        manager.cancel(tag, id)
    }

    private fun buildThread(
        threadId: Long,
        address: String,
        label: String,
        style: NotificationCompat.MessagingStyle,
        alert: Boolean,
    ): Notification {
        val remoteInput = RemoteInput.Builder(QuickReplyReceiver.KEY_REPLY).setLabel("Reply").build()
        val reply = NotificationCompat.Action.Builder(R.drawable.ic_notification, "Reply", quickReply(threadId, address, label))
            .addRemoteInput(remoteInput)
            .setAllowGeneratedReplies(true)
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
            .setShowsUserInterface(false)
            .build()
        val read = NotificationCompat.Action.Builder(R.drawable.ic_notification, "Mark read", markRead(threadId, TAG_THREAD, threadId.toInt()))
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
            .setShowsUserInterface(false)
            .build()
        return NotificationCompat.Builder(context, CHANNEL_MESSAGES)
            .setSmallIcon(R.drawable.ic_notification)
            .setStyle(style)
            .setContentTitle(label)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setOnlyAlertOnce(!alert)
            .setSilent(!alert)
            .setShowWhen(true)
            .setContentIntent(openThread(threadId))
            .addAction(reply)
            .addAction(read)
            .build()
    }

    private fun existingStyle(threadId: Long): NotificationCompat.MessagingStyle? {
        val system = context.getSystemService(NotificationManager::class.java) ?: return null
        val active = runCatching { system.activeNotifications }.getOrNull() ?: return null
        val match = active.firstOrNull { it.tag == TAG_THREAD && it.id == threadId.toInt() } ?: return null
        return NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(match.notification)
    }

    @SuppressLint("MissingPermission") // checked by canPost()
    private fun post(tag: String, id: Int, notification: Notification) {
        if (!canPost()) return
        manager.notify(tag, id, notification)
    }

    private fun openThread(threadId: Long): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .setAction(ACTION_OPEN_THREAD)
            .putExtra(EXTRA_THREAD_ID, threadId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            context,
            threadId.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun quickReply(threadId: Long, address: String, label: String): PendingIntent {
        val intent = Intent(context, QuickReplyReceiver::class.java)
            .setAction(QuickReplyReceiver.ACTION_REPLY)
            .putExtra(EXTRA_THREAD_ID, threadId)
            .putExtra(EXTRA_ADDRESS, address)
            .putExtra(EXTRA_LABEL, label)
        // Mutable: the system writes the typed reply into it.
        return PendingIntent.getBroadcast(
            context,
            threadId.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
    }

    private fun markRead(threadId: Long, tag: String, id: Int): PendingIntent {
        val intent = Intent(context, NotificationActionReceiver::class.java)
            .setAction(NotificationActionReceiver.ACTION_MARK_READ)
            .putExtra(EXTRA_THREAD_ID, threadId)
            .putExtra(EXTRA_TAG, tag)
            .putExtra(EXTRA_ID, id)
        return PendingIntent.getBroadcast(
            context,
            "$tag:$id:read".hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun copyCode(code: String, sms: IncomingSms): PendingIntent {
        val intent = Intent(context, NotificationActionReceiver::class.java)
            .setAction(NotificationActionReceiver.ACTION_COPY_CODE)
            .putExtra(EXTRA_CODE, code)
            .putExtra(EXTRA_THREAD_ID, sms.threadId)
            .putExtra(EXTRA_TAG, TAG_CODE)
            .putExtra(EXTRA_ID, sms.messageId.toInt())
        return PendingIntent.getBroadcast(
            context,
            "$TAG_CODE:${sms.messageId}:copy".hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        const val CHANNEL_MESSAGES = "messages"
        const val CHANNEL_CODES = "codes"
        const val TAG_THREAD = "thread"
        const val TAG_CODE = "code"

        const val ACTION_OPEN_THREAD = "com.essage.action.OPEN_THREAD"
        const val EXTRA_THREAD_ID = "com.essage.extra.THREAD_ID"
        const val EXTRA_ADDRESS = "com.essage.extra.ADDRESS"
        const val EXTRA_LABEL = "com.essage.extra.LABEL"
        const val EXTRA_CODE = "com.essage.extra.CODE"
        const val EXTRA_TAG = "com.essage.extra.TAG"
        const val EXTRA_ID = "com.essage.extra.ID"

        private const val CODE_TIMEOUT_MS = 15 * 60 * 1000L
    }
}
