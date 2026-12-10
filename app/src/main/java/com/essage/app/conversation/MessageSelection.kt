package com.essage.app.conversation

import com.essage.app.R
import com.essage.app.util.AppText
import com.essage.app.util.ByteSize
import com.essage.core.telephony.Direction
import com.essage.core.telephony.Message
import com.essage.core.telephony.MessageDetails
import com.essage.core.telephony.MessageStatus
import com.essage.core.telephony.SimCard
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Messages picked in a conversation, by [ConversationEntries.keyOf]. Empty means selection mode
 * is off. Pure and immutable; the view model holds the current value.
 */
data class MessageSelection(val keys: Set<String> = emptySet()) {
    val isActive: Boolean get() = keys.isNotEmpty()
    val count: Int get() = keys.size

    operator fun contains(key: String): Boolean = key in keys

    /** A long-press: starts selection mode with [key], or toggles it when already selecting. */
    fun longPress(key: String): MessageSelection = if (isActive) toggle(key) else MessageSelection(setOf(key))

    /** A tap while selecting adds or removes [key]; removing the last one ends selection mode. */
    fun toggle(key: String): MessageSelection = MessageSelection(if (key in keys) keys - key else keys + key)

    /** Drops keys whose messages are gone (deleted, or a failed copy replaced by a retry). */
    fun retain(present: Set<String>): MessageSelection =
        if (keys.all { it in present }) this else MessageSelection(keys.filterTo(LinkedHashSet()) { it in present })

    /** The selected messages out of [messages], oldest first whatever order they were picked in. */
    fun pick(messages: List<Message>): List<Message> =
        messages.filter { ConversationEntries.keyOf(it) in keys }.sortedWith(compareBy({ it.dateMillis }, { it.isMms }, { it.id }))

    companion object {
        val None = MessageSelection()
    }
}

/** Text of several messages put together for Copy, Share and Forward. */
object ForwardText {

    /**
     * Bodies of [messages] in time order, one per line; media-only messages add nothing.
     * A subject without a body stands in for it. With [withSubject] (Forward: the text is sent
     * on as a new message, and MMS sending has no subject of its own) a subject that comes
     * with a body goes in front of it on its own line, so it isn't lost.
     */
    fun join(messages: List<Message>, withSubject: Boolean = false): String = messages
        .sortedWith(compareBy({ it.dateMillis }, { it.isMms }, { it.id }))
        .map { message ->
            val body = message.body.trim()
            val subject = message.subject?.trim().orEmpty()
            when {
                body.isEmpty() -> subject
                withSubject && subject.isNotEmpty() && subject != body -> "$subject\n$body"
                else -> body
            }
        }
        .filter { it.isNotEmpty() }
        .joinToString("\n")
}

/** Whether any of the [selection]'s bubbles carries a one-time code, so a copy of it is sensitive. */
fun selectionHasCode(entries: List<ConversationEntry>?, selection: MessageSelection): Boolean =
    selection.isActive && entries.orEmpty().any { it is ConversationEntry.Bubble && it.code != null && it.key in selection }

/** One label / value line of the message details sheet. */
data class DetailRow(val label: String, val value: String)

/** The words of the details sheet. The defaults are English; the screen passes [localized]. */
data class DetailLabels(
    val type: String = "Type",
    val to: String = "To",
    val from: String = "From",
    val sent: String = "Sent",
    val received: String = "Received",
    val delivered: String = "Delivered",
    val sim: String = "SIM",
    val size: String = "Size",
    val status: String = "Status",
    val mms: String = "MMS",
    val sms: String = "SMS",
    val slot: (Int) -> String = { "SIM $it" },
    val statusReceived: String = "Received",
    val statusSending: String = "Sending",
    val statusWaiting: String = "Waiting for service",
    val statusSent: String = "Sent",
    val statusDelivered: String = "Delivered",
    val statusFailed: String = "Not sent",
) {
    companion object {
        /** The labels in the app language (see [AppText]). */
        fun localized(): DetailLabels = DetailLabels(
            type = AppText.get(R.string.conv_detail_type),
            to = AppText.get(R.string.conv_detail_to),
            from = AppText.get(R.string.conv_detail_from),
            sent = AppText.get(R.string.conv_detail_sent),
            received = AppText.get(R.string.conv_detail_received),
            delivered = AppText.get(R.string.conv_detail_delivered),
            sim = AppText.get(R.string.conv_detail_sim),
            size = AppText.get(R.string.conv_detail_size),
            status = AppText.get(R.string.conv_detail_status),
            mms = AppText.get(R.string.conv_type_mms),
            sms = AppText.get(R.string.conv_type_sms),
            slot = { AppText.get(R.string.conv_sim_slot, it) },
            statusReceived = AppText.get(R.string.conv_state_received),
            statusSending = AppText.get(R.string.conv_state_sending),
            statusWaiting = AppText.get(R.string.conv_state_waiting),
            statusSent = AppText.get(R.string.conv_state_sent),
            statusDelivered = AppText.get(R.string.conv_state_delivered),
            statusFailed = AppText.get(R.string.conv_state_not_sent),
        )
    }
}

/** The lines of the details sheet for one message. Pure, so the labels can be tested. */
object MessageDetailRows {

    fun build(
        message: Message,
        details: MessageDetails?,
        /** Names addresses: the contact name, or the address itself. */
        label: (String) -> String,
        /** Every address of the thread, for "To" of outgoing messages. */
        threadAddresses: List<String>,
        sims: List<SimCard>,
        zone: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.getDefault(),
        labels: DetailLabels = DetailLabels(),
    ): List<DetailRow> {
        val formatter = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm:ss", locale)
        fun time(millis: Long): String = formatter.format(Instant.ofEpochMilli(millis).atZone(zone))
        val outgoing = message.direction == Direction.Outgoing
        val rows = ArrayList<DetailRow>()
        rows += DetailRow(labels.type, if (message.isMms) labels.mms else labels.sms)
        if (outgoing) {
            val to = details?.to?.takeIf { it.isNotEmpty() } ?: threadAddresses.ifEmpty { listOf(message.address) }
            rows += DetailRow(labels.to, to.filter { it.isNotBlank() }.joinToString(", ") { describe(it, label) })
        } else {
            rows += DetailRow(labels.from, describe(message.address, label))
            val others = details?.to.orEmpty()
            if (others.size > 1) rows += DetailRow(labels.to, others.joinToString(", ") { describe(it, label) })
        }
        val sent = details?.sentMillis ?: if (outgoing) message.dateMillis else null
        if (sent != null) rows += DetailRow(labels.sent, time(sent))
        if (!outgoing) rows += DetailRow(labels.received, time(details?.receivedMillis ?: message.dateMillis))
        details?.deliveredMillis?.let { rows += DetailRow(labels.delivered, time(it)) }
        val sim = sims.firstOrNull { it.subscriptionId == message.subscriptionId }
        if (sim != null) rows += DetailRow(labels.sim, SimChoice.slotLabel(sim, labels.slot) + " · " + sim.label)
        if (message.isMms) {
            val size = details?.sizeBytes ?: message.pendingDownload?.sizeBytes
            if (size != null && size > 0) rows += DetailRow(labels.size, ByteSize.format(size))
        }
        rows += DetailRow(labels.status, status(message.status, labels))
        return rows
    }

    private fun describe(address: String, label: (String) -> String): String {
        val name = label(address)
        return if (name == address || name.isBlank()) address else "$name ($address)"
    }

    fun status(status: MessageStatus, labels: DetailLabels = DetailLabels()): String = when (status) {
        MessageStatus.Received -> labels.statusReceived
        MessageStatus.Sending -> labels.statusSending
        MessageStatus.Waiting -> labels.statusWaiting
        MessageStatus.Sent -> labels.statusSent
        MessageStatus.Delivered -> labels.statusDelivered
        MessageStatus.Failed -> labels.statusFailed
    }
}
