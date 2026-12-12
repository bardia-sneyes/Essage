package com.essage.app.notifications

import com.essage.app.conversation.Quotes
import com.essage.app.settings.NotificationPreview
import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.os.Bundle
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import android.content.pm.PackageManager
import android.os.Build
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import androidx.core.content.LocusIdCompat
import androidx.core.graphics.drawable.IconCompat
import com.essage.app.MainActivity
import com.essage.app.R
import com.essage.app.util.ByteSize
import com.essage.core.telephony.IncomingSms
import com.essage.core.telephony.WaitingMms
import com.essage.core.telephony.Brand
import com.essage.core.telephony.Recipient

/** Builds and posts every notification Essage shows. Safe to call from any thread. */
class Notifier(
    private val context: Context,
    /** Senders whose texts stay off the lock screen whatever [preview] says: a bank's amounts and balances. */
    private val hideOnLockScreen: (address: String) -> Boolean = { false },
    /** What message notifications show of the text (Settings > Privacy). */
    private val preview: () -> NotificationPreview = { NotificationPreview.Show },
) {
    private val manager = NotificationManagerCompat.from(context)
    private val me: Person = Person.Builder().setName(context.getString(R.string.inbox_notif_you)).setKey("self").build()

    private class RecentStyle(val style: NotificationCompat.MessagingStyle, val at: Long)

    private val threadLock = Any()
    private val recentStyles = HashMap<Long, RecentStyle>()

    /** Shortcuts, per-thread channels and bubbles that make threads system "conversations". */
    val conversations = ConversationShortcuts(context)

    fun createChannels() {
        val messages = NotificationChannelCompat.Builder(CHANNEL_MESSAGES, NotificationManagerCompat.IMPORTANCE_HIGH)
            .setName(context.getString(R.string.inbox_channel_messages))
            .setDescription(context.getString(R.string.inbox_channel_messages_description))
            .build()
        val codes = NotificationChannelCompat.Builder(CHANNEL_CODES, NotificationManagerCompat.IMPORTANCE_HIGH)
            .setName(context.getString(R.string.inbox_channel_codes))
            .setDescription(context.getString(R.string.inbox_channel_codes_description))
            .build()
        // Held back by Android for a foreground service's first seconds, so normally never seen.
        val receiving = NotificationChannelCompat.Builder(CHANNEL_RECEIVING, NotificationManagerCompat.IMPORTANCE_MIN)
            .setName(context.getString(R.string.inbox_channel_receiving))
            .setShowBadge(false)
            .build()
        val flash = NotificationChannelCompat.Builder(CHANNEL_FLASH, NotificationManagerCompat.IMPORTANCE_HIGH)
            .setName(context.getString(R.string.notify_channel_flash))
            .setDescription(context.getString(R.string.notify_channel_flash_description))
            .build()
        manager.createNotificationChannelsCompat(listOf(messages, codes, receiving, flash))
    }

    /** For [com.essage.app.receiver.IncomingBoostService], while a new text is being handled. */
    fun receivingNotification(): Notification =
        NotificationCompat.Builder(context, CHANNEL_RECEIVING)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.inbox_notif_receiving))
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setSilent(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_DEFERRED)
            .build()

    /** Stands in for a message's text when previews are hidden. */
    private fun hiddenText(): String = context.getString(R.string.inbox_new_message)

    fun canPost(): Boolean {
        if (!manager.areNotificationsEnabled()) return false
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    /**
     * Adds [sms] to its thread's MessagingStyle notification, creating it if needed. [groupName]
     * is the name the user gave the conversation; it titles the notification instead of the sender.
     * [silent] when a popup already announced it. [realert] when it was posted silently for a popup
     * that then never showed: the same notification, with its sound after all.
     */
    fun showMessage(sms: IncomingSms, sender: Recipient, groupName: String? = null, silent: Boolean = false, realert: Boolean = false) {
        val icon = ConversationAvatar.icon(context, sender.label, sender.brand)
        val person = ConversationAvatar.person(sms.address, sender.label, icon)
        val text = if (preview() == NotificationPreview.Hide) hiddenText() else previewText(sms)
        val title = groupName ?: sender.label
        val titleIcon = if (groupName != null) ConversationAvatar.icon(context, groupName) else icon
        // One text at a time per thread: two close together would both start from the same old
        // style and the later post would drop the earlier text.
        synchronized(threadLock) {
            val style = existingStyle(sms.threadId) ?: NotificationCompat.MessagingStyle(me)
            val posted = realert && style.messages.any { it.timestamp == sms.dateMillis && it.text == text }
            if (!posted) style.addMessage(text, sms.dateMillis, person)
            if (groupName != null) style.setConversationTitle(groupName).setGroupConversation(true)
            // A new message is one of the two moments the shortcut is refreshed (rate limits).
            conversations.publish(sms.threadId, title, if (groupName != null) null else sms.address, icon = titleIcon)
            post(TAG_THREAD, sms.threadId.toInt(), buildThread(sms.threadId, title, style, alert = !silent, icon = titleIcon, hidden = hideOnLockScreen(sms.address)))
            recentStyles[sms.threadId] = RecentStyle(style, System.currentTimeMillis())
        }
    }

    /** After the user sent something in [threadId]: refresh its shortcut so it ranks as recent. */
    fun publishConversation(threadId: Long, label: String, address: String?, brand: Brand? = null) {
        conversations.publish(threadId, label, address, brand)
    }

    private fun previewText(sms: IncomingSms): String {
        // A reply's quote line is for the thread; the notification shows what was said.
        val body = Quotes.parse(sms.body)?.reply ?: sms.body
        return when {
            sms.attachmentCount == 0 -> body
            body.isBlank() -> context.resources.getQuantityString(R.plurals.inbox_notif_attachments, sms.attachmentCount, sms.attachmentCount)
            else -> context.getString(R.string.inbox_notif_body_more_attachments, body, sms.attachmentCount)
        }
    }

    /** After a quick reply: shows the sent text in the thread notification and stops the spinner. */
    fun showReply(threadId: Long, address: String, label: String, body: String, failed: Boolean, brand: Brand? = null) {
        val shown = if (preview() == NotificationPreview.Hide) context.getString(R.string.inbox_notif_reply) else body
        val text = if (failed) context.getString(R.string.inbox_notif_not_sent, shown) else shown
        val icon = ConversationAvatar.icon(context, label, brand)
        synchronized(threadLock) {
            val style = existingStyle(threadId) ?: return
            style.addMessage(text, System.currentTimeMillis(), null as Person?)
            // A group's shortcut has no single person behind it.
            if (!failed) conversations.publish(threadId, label, if (style.isGroupConversation) null else address, icon = icon)
            post(TAG_THREAD, threadId.toInt(), buildThread(threadId, label, style, alert = false, icon = icon, hidden = hideOnLockScreen(address)))
            recentStyles[threadId] = RecentStyle(style, System.currentTimeMillis())
        }
    }

    /**
     * "Not sent to X": a message failed after the user left it (no answer from the network, or no
     * service for too long). Tapping opens the thread, where the message can be retried.
     */
    fun showNotSent(threadId: Long, label: String, body: String, failedAtMillis: Long, brand: Brand? = null) {
        // One card per thread: it stands for every failure since the oldest one not yet resolved.
        val since = notSentSince(threadId)?.let { minOf(it, failedAtMillis) } ?: failedAtMillis
        val text = if (body.isBlank() || preview() == NotificationPreview.Hide) {
            context.getString(R.string.inbox_notif_not_sent_hint)
        } else {
            Quotes.parse(body)?.reply ?: body
        }
        val notification = NotificationCompat.Builder(context, conversations.channelFor(threadId))
            .setSmallIcon(R.drawable.ic_notification)
            .setLargeIcon(ConversationAvatar.bitmap(context, label, brand, largeIconPx()))
            .setContentTitle(context.getString(R.string.inbox_notif_not_sent_to, label))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setShowWhen(true)
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openThread(threadId))
            .addExtras(Bundle().apply { putLong(EXTRA_NOT_SENT_SINCE, since) })
            .build()
        post(ConversationIds.notSentTag(threadId), 0, notification)
    }

    /** When the oldest failure behind [threadId]'s "Not sent" card happened; null when none is showing. */
    fun notSentSince(threadId: Long): Long? {
        val tag = ConversationIds.notSentTag(threadId)
        return activeNotifications().firstOrNull { it.tag == tag }
            ?.notification?.extras?.getLong(EXTRA_NOT_SENT_SINCE, -1L)?.takeIf { it >= 0 }
    }

    fun cancelNotSent(threadId: Long) = manager.cancel(ConversationIds.notSentTag(threadId), 0)

    /**
     * An MMS waiting on the carrier because auto-download is off: "Picture message from X",
     * tap (or Download) fetches it. The downloaded message then notifies like any other.
     */
    fun showWaitingMms(mms: WaitingMms, sender: Recipient) {
        val download = downloadMms(mms)
        val detail = buildString {
            append(context.getString(R.string.inbox_notif_tap_to_download))
            if (mms.sizeBytes > 0) append(" · ").append(ByteSize.format(mms.sizeBytes))
        }
        val notification = NotificationCompat.Builder(context, conversations.channelFor(mms.threadId))
            .setSmallIcon(R.drawable.ic_notification)
            .setLargeIcon(ConversationAvatar.bitmap(context, sender.label, sender.brand, largeIconPx()))
            .setContentTitle(context.getString(R.string.inbox_notif_picture_from, sender.label))
            .setContentText(mms.subject?.takeIf { it.isNotBlank() }?.let { "$it · $detail" } ?: detail)
            .setWhen(mms.dateMillis)
            .setShowWhen(true)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(download)
            .addAction(
                NotificationCompat.Action.Builder(R.drawable.ic_notification, context.getString(R.string.inbox_notif_download), download)
                    .setShowsUserInterface(false)
                    .build(),
            )
            .build()
        post(ConversationIds.pendingMmsTag(mms.threadId), mms.messageId.toInt(), notification)
    }

    /**
     * Heads-up card for a one-time code: "<code> · <sender>" with a Copy action.
     * [silent] when the overlay already announced it. [realert] when it was posted silently for a
     * popup that then never showed: it is posted afresh so it drops down after all.
     * [privacy] says where the code may appear ([CodePrivacy.of]).
     */
    fun showCode(
        sms: IncomingSms,
        sender: Recipient,
        code: String,
        silent: Boolean,
        privacy: CodePrivacy,
        realert: Boolean = false,
    ) {
        val id = sms.messageId.toInt()
        val tag = ConversationIds.codeTag(sms.isMms)
        // Only-alert-once would keep an update quiet; a new post alerts.
        if (realert) manager.cancel(tag, id)
        val masked = CODE_MASK.repeat(code.length.coerceIn(4, 8))
        val unlockHint = context.getString(R.string.inbox_notif_unlock_to_see)
        // Hidden previews: the card shows no code, so there is nothing to copy either.
        val copy = if (privacy.maskInShade) null else copyCode(code, sms, tag)
        val shownCode = if (privacy.maskInShade) masked else code
        val expandedCaption = if (privacy.maskInShade) context.getString(R.string.notify_code_hidden) else null
        // Laid out like the code popup, on the shade and the lock screen. The title and text stay
        // for watches, Always On Display and anything else that ignores custom views.
        val builder = NotificationCompat.Builder(context, CHANNEL_CODES)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(if (privacy.maskInShade) context.getString(R.string.inbox_notif_code_from, sender.label) else "$code · ${sender.label}")
            .setContentText(if (privacy.maskInShade) context.getString(R.string.notify_code_hidden) else sms.body)
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(codeView(R.layout.notif_code_collapsed, shownCode, sender.label, copy))
            .setCustomBigContentView(codeView(R.layout.notif_code_expanded, shownCode, sender.label, copy, expandedCaption))
            .setCustomHeadsUpContentView(codeView(R.layout.notif_code_collapsed, shownCode, sender.label, copy))
            .setWhen(sms.dateMillis)
            .setShowWhen(true)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setSilent(silent)
            .setOnlyAlertOnce(true)
            .setTimeoutAfter(CODE_TIMEOUT_MS)
            .setContentIntent(openThread(sms.threadId))
        if (copy != null) {
            builder.addAction(
                NotificationCompat.Action.Builder(R.drawable.ic_notification, context.getString(R.string.inbox_notif_copy), copy)
                    .setShowsUserInterface(false)
                    .build(),
            )
        }
        builder.addAction(
            NotificationCompat.Action.Builder(R.drawable.ic_notification, context.getString(R.string.inbox_mark_read), markRead(sms.threadId, tag, id))
                .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
                .setShowsUserInterface(false)
                .build(),
        )
        if (privacy.maskOnLockScreen || privacy.maskInShade) {
            // The same card with the code masked; unlocking shows the real one.
            val publicVersion = NotificationCompat.Builder(context, CHANNEL_CODES)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(context.getString(R.string.inbox_notif_code_from, sender.label))
                .setContentText(if (privacy.maskInShade) context.getString(R.string.notify_code_hidden) else unlockHint)
                .setStyle(NotificationCompat.DecoratedCustomViewStyle())
                .setCustomContentView(codeView(R.layout.notif_code_collapsed, masked, sender.label, null))
                .setCustomBigContentView(codeView(R.layout.notif_code_expanded, masked, sender.label, null, expandedCaption ?: unlockHint))
                .build()
            builder.setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(publicVersion)
        } else {
            builder.setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        }
        post(tag, id, builder.build())
    }

    /**
     * A Class 0 ("flash") text: the sender meant it to be read at once, so it drops down in full
     * on its own high-priority channel, whatever the thread's mute or notification settings say.
     * Previews follow the privacy setting like any message notification. It is stored like any
     * other text, so the thread keeps it.
     */
    fun showFlash(sms: IncomingSms, sender: Recipient) {
        val hide = preview() == NotificationPreview.Hide
        val text = if (hide) hiddenText() else previewText(sms)
        val builder = NotificationCompat.Builder(context, CHANNEL_FLASH)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(sender.label)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setWhen(sms.dateMillis)
            .setShowWhen(true)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openThread(sms.threadId))
            .addAction(
                NotificationCompat.Action.Builder(R.drawable.ic_notification, context.getString(R.string.inbox_mark_read), markRead(sms.threadId, TAG_FLASH, sms.messageId.toInt()))
                    .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
                    .setShowsUserInterface(false)
                    .build(),
            )
        if (preview() != NotificationPreview.Show) {
            val publicVersion = NotificationCompat.Builder(context, CHANNEL_FLASH)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(context.getString(R.string.notify_flash_title))
                .setContentText(hiddenText())
                .build()
            builder.setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(publicVersion)
        }
        post(TAG_FLASH, sms.messageId.toInt(), builder.build())
    }

    /**
     * The thread is on screen: its notifications are read. A bubbled one stays, because cancelling
     * it would also close the bubble the user may be reading it in.
     */
    fun cancelThread(threadId: Long) {
        val active = activeNotifications()
        val bubbled = active.any {
            it.tag == TAG_THREAD && it.id == threadId.toInt() &&
                it.notification.flags and Notification.FLAG_BUBBLE != 0
        }
        if (!bubbled) {
            manager.cancel(TAG_THREAD, threadId.toInt())
            synchronized(threadLock) { recentStyles.remove(threadId) }
        }
        cancelWaitingMms(threadId, active)
        cancelNotSent(threadId)
    }

    /**
     * "Mark all read": every thread notification goes, bubbled ones aside (see [cancelThread]).
     * Code cards stay until they time out, since the code may still be needed.
     */
    fun cancelAllThreads() {
        val active = activeNotifications()
        active.filter { it.tag == TAG_THREAD && it.notification.flags and Notification.FLAG_BUBBLE == 0 }
            .forEach {
                manager.cancel(TAG_THREAD, it.id)
                synchronized(threadLock) { recentStyles.remove(it.id.toLong()) }
            }
        active.filter { it.tag?.startsWith(ConversationIds.PENDING_MMS_TAG_PREFIX) == true }
            .forEach { manager.cancel(it.tag, it.id) }
    }

    /** A thread was deleted: its notifications, bubble, shortcut and own channel all go. */
    fun onThreadDeleted(threadId: Long) {
        manager.cancel(TAG_THREAD, threadId.toInt())
        synchronized(threadLock) { recentStyles.remove(threadId) }
        cancelWaitingMms(threadId, activeNotifications())
        cancelNotSent(threadId)
        conversations.remove(threadId)
    }

    private fun cancelWaitingMms(threadId: Long, active: List<StatusBarNotification>) {
        val tag = ConversationIds.pendingMmsTag(threadId)
        active.filter { it.tag == tag }.forEach { manager.cancel(tag, it.id) }
    }

    private fun activeNotifications(): List<StatusBarNotification> {
        val system = context.getSystemService(NotificationManager::class.java) ?: return emptyList()
        return runCatching { system.activeNotifications.toList() }.getOrDefault(emptyList())
    }

    private fun largeIconPx(): Int =
        (LARGE_ICON_DP * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)

    fun cancel(tag: String, id: Int) {
        manager.cancel(tag, id)
    }

    private fun buildThread(
        threadId: Long,
        label: String,
        style: NotificationCompat.MessagingStyle,
        alert: Boolean,
        icon: IconCompat,
        hidden: Boolean,
    ): Notification {
        val remoteInput = RemoteInput.Builder(QuickReplyReceiver.KEY_REPLY).setLabel(context.getString(R.string.inbox_notif_reply)).build()
        val reply = NotificationCompat.Action.Builder(R.drawable.ic_notification, context.getString(R.string.inbox_notif_reply), quickReply(threadId))
            .addRemoteInput(remoteInput)
            .setAllowGeneratedReplies(true)
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
            .setShowsUserInterface(false)
            .build()
        val read = NotificationCompat.Action.Builder(R.drawable.ic_notification, context.getString(R.string.inbox_mark_read), markRead(threadId, TAG_THREAD, threadId.toInt()))
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
            .setShowsUserInterface(false)
            .build()
        val shortcutId = ConversationIds.shortcutId(threadId)
        // The user turns the bubble on or off per conversation in the system; this only offers it.
        val bubble = NotificationCompat.BubbleMetadata.Builder(bubbleIntent(threadId), icon)
            .setDesiredHeight(BUBBLE_HEIGHT_DP)
            .build()
        val builder = NotificationCompat.Builder(context, conversations.channelFor(threadId))
        if (preview() != NotificationPreview.Show || hidden) {
            // The lock screen gets neither the sender nor the text; for a bank only the text is held back.
            val publicVersion = NotificationCompat.Builder(context, conversations.channelFor(threadId))
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(if (preview() == NotificationPreview.Show) label else "Essage")
                .setContentText(hiddenText())
                .build()
            builder.setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(publicVersion)
        }
        return builder
            .setSmallIcon(R.drawable.ic_notification)
            .setStyle(style)
            .setShortcutId(shortcutId)
            .setLocusId(LocusIdCompat(shortcutId))
            .setBubbleMetadata(bubble)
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

    /**
     * The thread's notification history. [activeNotifications] can lag a post made a moment ago,
     * so a style posted in the last few seconds is used when it holds more than what is showing.
     * Call with [threadLock] held.
     */
    private fun existingStyle(threadId: Long): NotificationCompat.MessagingStyle? {
        val match = activeNotifications().firstOrNull { it.tag == TAG_THREAD && it.id == threadId.toInt() }
        val shown = match?.let { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(it.notification) }
        val recent = recentStyles[threadId]?.takeIf { System.currentTimeMillis() - it.at < RECENT_STYLE_MS }?.style
        return when {
            recent == null -> shown
            shown == null || recent.messages.size > shown.messages.size -> recent
            else -> shown
        }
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

    private fun bubbleIntent(threadId: Long): PendingIntent =
        // Mutable: the system adds the bubble's own launch state to it.
        PendingIntent.getActivity(
            context,
            threadId.toInt(),
            conversations.bubbleIntent(threadId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )

    private fun downloadMms(mms: WaitingMms): PendingIntent {
        val intent = Intent(context, NotificationActionReceiver::class.java)
            .setAction(NotificationActionReceiver.ACTION_DOWNLOAD_MMS)
            .putExtra(EXTRA_MESSAGE_ID, mms.messageId)
            .putExtra(EXTRA_THREAD_ID, mms.threadId)
            .putExtra(EXTRA_TAG, ConversationIds.pendingMmsTag(mms.threadId))
            .putExtra(EXTRA_ID, mms.messageId.toInt())
        return PendingIntent.getBroadcast(
            context,
            "mms:${mms.messageId}:download".hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun quickReply(threadId: Long): PendingIntent {
        // Only the thread id: the intent is mutable, so anything else in it could be overwritten
        // by whoever fills it in. The receiver looks the address, name and SIM up itself.
        val intent = Intent(context, QuickReplyReceiver::class.java)
            .setAction(QuickReplyReceiver.ACTION_REPLY)
            .putExtra(EXTRA_THREAD_ID, threadId)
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

    /** One of the popup-styled code layouts, filled in; tapping the code copies it when [copy] is given. */
    private fun codeView(layout: Int, code: String, sender: String, copy: PendingIntent?, caption: String? = null): RemoteViews =
        RemoteViews(context.packageName, layout).apply {
            setTextViewText(R.id.notif_code, code)
            setTextViewText(R.id.notif_sender, sender)
            if (caption != null) setTextViewText(R.id.notif_caption, caption)
            if (copy != null) setOnClickPendingIntent(R.id.notif_code, copy)
        }

    private fun copyCode(code: String, sms: IncomingSms, tag: String): PendingIntent {
        val intent = Intent(context, NotificationActionReceiver::class.java)
            .setAction(NotificationActionReceiver.ACTION_COPY_CODE)
            .putExtra(EXTRA_CODE, code)
            .putExtra(EXTRA_THREAD_ID, sms.threadId)
            .putExtra(EXTRA_TAG, tag)
            .putExtra(EXTRA_ID, sms.messageId.toInt())
        return PendingIntent.getBroadcast(
            context,
            "$tag:${sms.messageId}:copy".hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        const val CHANNEL_MESSAGES = "messages"
        const val CHANNEL_CODES = "codes"
        const val CHANNEL_RECEIVING = "receiving"
        const val CHANNEL_FLASH = "flash"
        const val TAG_THREAD = "thread"
        private const val EXTRA_NOT_SENT_SINCE = "com.essage.not_sent_since"
        const val TAG_CODE = "code"
        const val TAG_FLASH = "flash"

        const val ACTION_OPEN_THREAD = "com.essage.action.OPEN_THREAD"
        const val EXTRA_THREAD_ID = "com.essage.extra.THREAD_ID"
        private const val RECENT_STYLE_MS = 5_000L
        const val EXTRA_CODE = "com.essage.extra.CODE"
        const val EXTRA_TAG = "com.essage.extra.TAG"
        const val EXTRA_ID = "com.essage.extra.ID"
        const val EXTRA_MESSAGE_ID = "com.essage.extra.MESSAGE_ID"

        private const val BUBBLE_HEIGHT_DP = 600
        private const val LARGE_ICON_DP = 64

        private const val CODE_TIMEOUT_MS = 15 * 60 * 1000L
        private const val CODE_MASK = "•"
    }
}
