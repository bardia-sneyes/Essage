package com.essage.app.notifications

import com.essage.app.R
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.LocusIdCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.essage.app.MainActivity
import com.essage.core.telephony.Brand
import com.essage.core.telephony.Conversation

/**
 * Makes threads "conversations" to Android 11+ (and One UI): a long-lived sharing shortcut per
 * thread, an optional per-thread notification channel, and the system pages that control them.
 *
 * Shortcut updates are rate limited, so they are pushed only when a message arrives or is sent.
 */
class ConversationShortcuts(private val context: Context) {
    private val manager = NotificationManagerCompat.from(context)

    /** Publishes (or refreshes and moves to the top) [threadId]'s shortcut. Null if the system refused. */
    fun publish(
        threadId: Long,
        label: String,
        address: String?,
        brand: Brand? = null,
        icon: IconCompat = ConversationAvatar.icon(context, label, brand),
    ): ShortcutInfoCompat? {
        val info = build(threadId, label, address, icon)
        return try {
            ShortcutManagerCompat.pushDynamicShortcut(context, info)
            info
        } catch (e: RuntimeException) {
            // Rate limiting and a locked user both surface as IllegalStateException.
            Log.w(TAG, "Couldn't publish the shortcut for thread $threadId", e)
            null
        }
    }

    fun build(threadId: Long, label: String, address: String?, icon: IconCompat): ShortcutInfoCompat {
        val id = ConversationIds.shortcutId(threadId)
        val open = Intent(context, MainActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .putExtra(Notifier.EXTRA_THREAD_ID, threadId)
        return ShortcutInfoCompat.Builder(context, id)
            .setShortLabel(label)
            .setLongLabel(label)
            .setIcon(icon)
            .setPerson(ConversationAvatar.person(ConversationIds.personKey(threadId, address), label, icon))
            .setLongLived(true)
            .setLocusId(LocusIdCompat(id))
            .setCategories(setOf(ShortcutInfo.SHORTCUT_CATEGORY_CONVERSATION))
            .setIntent(open)
            .build()
    }

    /** Gives the shortcuts already published the name and avatar their conversation has now. */
    suspend fun refreshNames(conversationOf: suspend (threadId: Long) -> Conversation?) {
        val published = try {
            ShortcutManagerCompat.getDynamicShortcuts(context)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Couldn't read the shortcuts", e)
            return
        }
        val changed = published.mapNotNull { old ->
            val threadId = ConversationIds.threadIdOfShortcut(old.id) ?: return@mapNotNull null
            val conversation = conversationOf(threadId)?.takeIf { it.title.isNotBlank() } ?: return@mapNotNull null
            if (conversation.isGroup) return@mapNotNull null
            val label = conversation.title
            build(threadId, label, conversation.recipients.firstOrNull()?.address, ConversationAvatar.icon(context, label, conversation.brand))
        }
        if (changed.isEmpty()) return
        try {
            ShortcutManagerCompat.updateShortcuts(context, changed)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Couldn't rename the shortcuts", e)
        }
    }

    /** Drops a deleted thread's shortcut and channel, so it leaves Conversations and the share sheet. */
    fun remove(threadId: Long) {
        val id = ConversationIds.shortcutId(threadId)
        try {
            ShortcutManagerCompat.removeLongLivedShortcuts(context, listOf(id))
        } catch (e: RuntimeException) {
            Log.w(TAG, "Couldn't remove the shortcut for thread $threadId", e)
        }
        manager.deleteNotificationChannel(ConversationIds.channelId(threadId))
    }

    /** The channel a thread's notifications go to: its own once the user has one, else Messages. */
    fun channelFor(threadId: Long): String {
        val own = ConversationIds.channelId(threadId)
        return if (manager.getNotificationChannelCompat(own) != null) own else Notifier.CHANNEL_MESSAGES
    }

    /**
     * Creates [threadId]'s own channel if it has none: a child of Messages carrying the
     * conversation id, so the system lists its sound, vibration and importance per thread.
     */
    fun ensureChannel(threadId: Long, label: String): String {
        val id = ConversationIds.channelId(threadId)
        if (manager.getNotificationChannelCompat(id) == null) {
            val channel = NotificationChannelCompat.Builder(id, NotificationManagerCompat.IMPORTANCE_HIGH)
                .setName(label)
                .setDescription(context.getString(R.string.inbox_channel_thread_description))
                .setConversationId(Notifier.CHANNEL_MESSAGES, ConversationIds.shortcutId(threadId))
                .build()
            manager.createNotificationChannel(channel)
        }
        return id
    }

    /** The system page for this conversation's sound, vibration, priority and bubble. */
    fun notificationSettingsIntent(threadId: Long, label: String, address: String?, brand: Brand? = null): Intent {
        // The conversation page needs both the shortcut and the channel to exist.
        publish(threadId, label, address, brand)
        val channel = ensureChannel(threadId, label)
        val intent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // Parent channel + conversation id resolves to the conversation's own channel.
            intent.putExtra(Settings.EXTRA_CHANNEL_ID, Notifier.CHANNEL_MESSAGES)
            intent.putExtra(Settings.EXTRA_CONVERSATION_ID, ConversationIds.shortcutId(threadId))
        } else {
            intent.putExtra(Settings.EXTRA_CHANNEL_ID, channel)
        }
        return intent
    }

    /**
     * Where the user turns bubbles on for this conversation. The toggle lives on the conversation's
     * page; while the app's bubbles are off entirely, that page can't offer it, so the app's bubble
     * setting comes first.
     */
    fun bubbleSettingsIntent(threadId: Long, label: String, address: String?, brand: Brand? = null): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && appBubblesAllowed()) {
            notificationSettingsIntent(threadId, label, address, brand)
        } else {
            Intent(Settings.ACTION_APP_NOTIFICATION_BUBBLE_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }

    @Suppress("DEPRECATION")
    private fun appBubblesAllowed(): Boolean {
        val system = context.getSystemService(NotificationManager::class.java) ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            system.bubblePreference != NotificationManager.BUBBLE_PREFERENCE_NONE
        } else {
            system.areBubblesAllowed()
        }
    }

    /** The intent the bubble shows: [BubbleActivity] for this thread. */
    fun bubbleIntent(threadId: Long): Intent =
        Intent(context, BubbleActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .setData(Uri.parse(ConversationIds.bubbleUri(threadId)))
            .putExtra(Notifier.EXTRA_THREAD_ID, threadId)

    private companion object {
        const val TAG = "ConversationShortcuts"
    }
}
