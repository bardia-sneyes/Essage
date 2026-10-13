package com.essage.app.agents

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
import com.essage.app.notifications.ConversationAvatar
import com.essage.core.agents.Agent
import com.essage.core.agents.AgentEvents
import com.essage.core.agents.AgentMessage

/**
 * Agent notifications: replies as a conversation (MessagingStyle, with inline Reply), Claude
 * Code permission prompts with Allow and Deny, and the quiet ongoing notice of the background
 * connection. Nothing rings for the chat that is on screen or for a muted agent.
 */
class AgentNotifier(private val context: Context) : AgentEvents {
    private val manager = NotificationManagerCompat.from(context)
    private val me: Person get() = Person.Builder().setName(context.getString(R.string.agent_notification_you)).setKey("self").build()

    fun createChannels() {
        manager.createNotificationChannelsCompat(
            listOf(
                NotificationChannelCompat.Builder(CHANNEL_REPLIES, NotificationManagerCompat.IMPORTANCE_HIGH)
                    .setName(context.getString(R.string.agent_channel_replies_name))
                    .setDescription(context.getString(R.string.agent_channel_replies_description))
                    .build(),
                NotificationChannelCompat.Builder(CHANNEL_LINK, NotificationManagerCompat.IMPORTANCE_MIN)
                    .setName(context.getString(R.string.agent_channel_link_name))
                    .setDescription(context.getString(R.string.agent_channel_link_description))
                    .setShowBadge(false)
                    .build(),
            ),
        )
    }

    override fun onReply(agent: Agent, message: AgentMessage) {
        if (agent.muted || ActiveAgentChat.isShowing(agent.id)) return
        val icon = ConversationAvatar.icon(context, agent.name)
        val person = Person.Builder().setKey("agent:${agent.id}").setName(agent.name).setIcon(icon).setBot(true).build()
        val style = existingStyle(agent.id) ?: NotificationCompat.MessagingStyle(me)
        style.addMessage(plainPreview(message.text).take(MAX_PREVIEW), message.createdAt, person)
        post(TAG_REPLY, agent.id.toInt(), conversation(agent, style, alert = true))
    }

    override fun onPermission(agent: Agent, message: AgentMessage) {
        val request = message.permission ?: return
        if (ActiveAgentChat.isShowing(agent.id)) return
        val id = notificationId(agent.id, request.requestId)
        val detail = request.inputPreview.ifBlank { request.description }
        val notification = NotificationCompat.Builder(context, CHANNEL_REPLIES)
            .setSmallIcon(R.drawable.ic_notification)
            .setLargeIcon(ConversationAvatar.render(ConversationAvatar.spec(agent.name), largeIconPx()))
            .setContentTitle(context.getString(R.string.agent_wants_to_use, agent.name, request.toolName.ifBlank { context.getString(R.string.agent_a_tool) }))
            .setContentText(request.description.ifBlank { detail })
            .setStyle(NotificationCompat.BigTextStyle().bigText(listOf(request.description, detail).distinct().filter { it.isNotBlank() }.joinToString("\n\n")))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openChat(agent.id))
            .addExtras(android.os.Bundle().apply { putLong(EXTRA_AGENT_OWNER, agent.id) })
            .addAction(R.drawable.ic_notification, context.getString(R.string.agent_deny), action(AgentActionReceiver.ACTION_DENY, agent.id, request.requestId, id))
            .addAction(R.drawable.ic_notification, context.getString(R.string.agent_allow), action(AgentActionReceiver.ACTION_ALLOW, agent.id, request.requestId, id))
            .build()
        post(TAG_PERMISSION, id, notification)
    }

    /** After a reply sent from the notification: shows it in the thread and stops the spinner. */
    fun showSent(agent: Agent, text: String) {
        val style = existingStyle(agent.id) ?: return
        style.addMessage(text, System.currentTimeMillis(), null as Person?)
        post(TAG_REPLY, agent.id.toInt(), conversation(agent, style, alert = false))
    }

    fun cancelChat(agentId: Long) {
        manager.cancel(TAG_REPLY, agentId.toInt())
        activeNotifications().filter { it.tag == TAG_PERMISSION && it.notification.extras.getLong(EXTRA_AGENT_OWNER, -1L) == agentId }
            .forEach { manager.cancel(TAG_PERMISSION, it.id) }
    }

    fun cancelPermission(agentId: Long, requestId: String) {
        manager.cancel(TAG_PERMISSION, notificationId(agentId, requestId))
    }

    /** The ongoing notice of [AgentLinkService]. */
    fun linkNotification(count: Int): Notification =
        NotificationCompat.Builder(context, CHANNEL_LINK)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.agent_link_notification_title))
            .setContentText(context.resources.getQuantityString(R.plurals.agent_link_notification_text, count, count))
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .setShowWhen(false)
            .setContentIntent(
                PendingIntent.getActivity(
                    context,
                    LINK_REQUEST,
                    Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            .build()

    private fun conversation(agent: Agent, style: NotificationCompat.MessagingStyle, alert: Boolean): Notification {
        val remoteInput = RemoteInput.Builder(AgentActionReceiver.KEY_REPLY).setLabel(context.getString(R.string.agent_notification_reply_to, agent.name)).build()
        val reply = NotificationCompat.Action.Builder(
            R.drawable.ic_notification,
            context.getString(R.string.agent_notification_reply),
            action(AgentActionReceiver.ACTION_REPLY, agent.id, null, agent.id.toInt(), mutable = true),
        )
            .addRemoteInput(remoteInput)
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
            .setShowsUserInterface(false)
            .build()
        val read = NotificationCompat.Action.Builder(
            R.drawable.ic_notification,
            context.getString(R.string.agent_mark_read),
            action(AgentActionReceiver.ACTION_READ, agent.id, null, agent.id.toInt()),
        )
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
            .setShowsUserInterface(false)
            .build()
        return NotificationCompat.Builder(context, CHANNEL_REPLIES)
            .setSmallIcon(R.drawable.ic_notification)
            .setStyle(style)
            .setContentTitle(agent.name)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setOnlyAlertOnce(!alert)
            .setSilent(!alert)
            .setShowWhen(true)
            .setContentIntent(openChat(agent.id))
            .addAction(reply)
            .addAction(read)
            .build()
    }

    private fun existingStyle(agentId: Long): NotificationCompat.MessagingStyle? {
        val match = activeNotifications().firstOrNull { it.tag == TAG_REPLY && it.id == agentId.toInt() } ?: return null
        return NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(match.notification)
    }

    private fun activeNotifications() = runCatching {
        context.getSystemService(NotificationManager::class.java)?.activeNotifications?.toList().orEmpty()
    }.getOrDefault(emptyList())

    private fun canPost(): Boolean {
        if (!manager.areNotificationsEnabled()) return false
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission") // checked by canPost()
    private fun post(tag: String, id: Int, notification: Notification) {
        if (!canPost()) return
        manager.notify(tag, id, notification)
    }

    private fun openChat(agentId: Long): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .setAction(ACTION_OPEN_AGENT)
            .putExtra(EXTRA_AGENT_ID, agentId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            context,
            ("agent:$agentId").hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun action(action: String, agentId: Long, requestId: String?, notificationId: Int, mutable: Boolean = false): PendingIntent {
        val intent = Intent(context, AgentActionReceiver::class.java)
            .setAction(action)
            .putExtra(EXTRA_AGENT_ID, agentId)
            .putExtra(AgentActionReceiver.EXTRA_REQUEST_ID, requestId)
            .putExtra(AgentActionReceiver.EXTRA_NOTIFICATION_ID, notificationId)
        return PendingIntent.getBroadcast(
            context,
            "$action:$agentId:$requestId".hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or if (mutable) PendingIntent.FLAG_MUTABLE else PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun largeIconPx(): Int = (64 * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)

    companion object {
        const val CHANNEL_REPLIES = "agents"
        const val CHANNEL_LINK = "agents_link"
        const val TAG_REPLY = "agent"
        const val TAG_PERMISSION = "agent-permission"
        const val ACTION_OPEN_AGENT = "com.essage.action.OPEN_AGENT"
        const val EXTRA_AGENT_ID = "com.essage.extra.AGENT_ID"
        private const val EXTRA_AGENT_OWNER = "com.essage.extra.AGENT_OWNER"
        const val LINK_NOTIFICATION_ID = 0x0A6E
        private const val LINK_REQUEST = 0x0A6F
        private const val MAX_PREVIEW = 600

        fun notificationId(agentId: Long, requestId: String): Int = "$agentId:$requestId".hashCode()
    }
}
