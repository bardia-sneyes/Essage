package com.essage.app.backup

import com.essage.app.inbox.InboxClassifier
import com.essage.app.inbox.InboxItem
import com.essage.core.data.BackupAnnotator
import com.essage.core.data.BackupMessageInfo
import com.essage.core.data.OtpRuleSet
import com.essage.core.data.ParticipantKey
import com.essage.core.intelligence.Categorizer
import com.essage.core.intelligence.CategoryResult
import com.essage.core.intelligence.MessageCategory
import com.essage.core.intelligence.MessageInput
import com.essage.core.intelligence.PurposeModel
import com.essage.core.intelligence.SpamDecision
import com.essage.core.intelligence.SpamFilter
import com.essage.core.otp.OtpDetector

/**
 * The spam verdict the app would reach for one incoming message, and why. [reason] is one of
 * `blocked_sender`, `allow_list`, `user_spam_sender`, `user_spam_word`, `ads_model` (the ad filter's
 * model), `ads_learned` (the same, tipped by what the user taught it), `builtin_classifier`, `none`;
 * [details] are the categorizer's own machine-readable tags (`number-list:+98990*`, `word-list:win`, ...).
 */
internal data class SpamAnalysis(val isSpam: Boolean, val reason: String, val details: List<String>) {
    companion object {
        /**
         * Same order as the app: a blocked sender first, then the user's lists ([SpamFilter.judge]:
         * allow list, spam senders, spam words), then the built-in rules for whatever the lists leave open.
         */
        fun of(filter: SpamFilter, rules: Categorizer, input: MessageInput, blocked: Boolean): SpamAnalysis {
            if (blocked) return SpamAnalysis(true, "blocked_sender", emptyList())
            val verdict = filter.judge(input)
            val first = verdict.reasons.firstOrNull().orEmpty()
            return when (verdict.decision) {
                SpamDecision.NotSpam -> SpamAnalysis(false, "allow_list", verdict.reasons)
                SpamDecision.Spam -> SpamAnalysis(
                    true,
                    when {
                        first.startsWith("number-list:") -> "user_spam_sender"
                        first.startsWith("ads:") -> "ads_" + first.removePrefix("ads:")
                        else -> "user_spam_word"
                    },
                    verdict.reasons,
                )
                SpamDecision.Rules -> {
                    val result = filter.categorize(input, rules)
                    if (result.category == MessageCategory.Spam) {
                        SpamAnalysis(true, "builtin_classifier", result.reasons)
                    } else {
                        SpamAnalysis(false, "none", verdict.reasons)
                    }
                }
            }
        }
    }
}

/** A thread of the inbox as the thread analysis needs it. */
internal class AnalysisThread(val item: InboxItem, val archived: Boolean)

/**
 * The "export for analysis" fields: what the app itself makes of each message and each thread, so
 * a better spam detector can be built and tested offline against the same data. Needs no
 * app singletons (those are handed in by [createAnalysisAnnotator]); never exports a one-time code.
 *
 * @param rules the built-in rules alone (no user lists): "the category the app's categorizer gives
 * that message on its own".
 * @param blocked [ParticipantKey.normalize]d blocked addresses.
 * @param contactName the saved contact's name for an address, or null; cached here per address.
 * @param inbox the inbox's threads as the app shows them now, and whether every one was read for real.
 */
internal class AnalysisAnnotator(
    private val spam: SpamFilter,
    private val otpRules: OtpRuleSet,
    private val rules: Categorizer,
    private val blocked: Set<String>,
    private val contactName: suspend (String) -> String?,
    private val inbox: suspend () -> Pair<List<AnalysisThread>, Boolean>,
) : BackupAnnotator {

    private val contacts = HashMap<String, String?>()

    /** Per thread: incoming and outgoing messages seen while exporting. */
    private val counts = HashMap<Long, IntArray>()

    private suspend fun nameOf(address: String): String? {
        val key = ParticipantKey.normalize(address)
        if (key.isEmpty()) return null
        if (contacts.containsKey(key)) return contacts[key]
        return contactName(address).also { contacts[key] = it }
    }

    private fun isBlocked(address: String?): Boolean {
        val key = address?.let(ParticipantKey::normalize).orEmpty()
        return key.isNotEmpty() && key in blocked
    }

    override suspend fun message(message: BackupMessageInfo): Map<String, Any?> {
        counts.getOrPut(message.threadId) { IntArray(2) }[if (message.isIncoming) 0 else 1]++
        val address = message.address
        val name = address?.let { nameOf(it) }
        val fields = LinkedHashMap<String, Any?>()
        fields["threadId"] = message.threadId
        fields["isContact"] = name != null
        fields["contactName"] = name
        // Judging is for what others send; and an MMS without text has nothing to judge.
        val body = message.body.orEmpty()
        if (!message.isIncoming || body.isBlank()) return fields

        val input = MessageInput(
            body = body,
            sender = address,
            senderIsContact = name != null,
            timestampMillis = message.dateMillis,
        )
        val category: CategoryResult = rules.categorize(input)
        fields["category"] = category.category.name
        fields["categoryConfidence"] = category.confidence
        fields["categoryReasons"] = category.reasons

        val otp = OtpDetector.detect(body, address, otpRules.ruleFor(address))
        fields["otpDetected"] = otp != null && otp.confidence >= OtpDetector.POPUP_THRESHOLD
        fields["otpConfidence"] = otp?.confidence

        // What the on-device purpose model reads the text as, whatever the ad filter is set to.
        PurposeModel.bundled?.guess(body, address)?.let { guess ->
            fields["purpose"] = guess.purpose.name
            fields["purposeConfidence"] = guess.probabilities[guess.purpose.ordinal]
            fields["purposeMarketing"] = guess.marketing
            fields["purposeCoverage"] = guess.coverage
        }

        val blockedSender = isBlocked(address)
        val verdict = SpamAnalysis.of(spam, rules, input, blockedSender)
        fields["blockedSender"] = blockedSender
        fields["spamVerdict"] = if (verdict.isSpam) "spam" else "not_spam"
        fields["spamReason"] = verdict.reason
        fields["spamDetails"] = verdict.details
        return fields
    }

    override suspend fun threads(): List<Map<String, Any?>> {
        val (threads, settled) = inbox()
        return threads.map { thread ->
            val item = thread.item
            val conversation = item.conversation
            val sender = conversation.recipients.firstOrNull()?.address
            val seen = counts[item.threadId]
            val userSent = (seen?.get(1) ?: 0) > 0
            val isContact = InboxClassifier.isContact(conversation)
            val snippetCategory = if (item.hidden) {
                null
            } else {
                spam.categorize(
                    MessageInput(conversation.snippet, sender, isContact, timestampMillis = conversation.dateMillis),
                    rules,
                ).category.name
            }
            mapOf(
                "threadId" to item.threadId,
                "addresses" to item.addresses,
                "contactNames" to conversation.recipients.mapNotNull { it.displayName },
                "isGroup" to conversation.isGroup,
                "isContact" to isContact,
                "inboxCategory" to item.category.name,
                // False while the app was still sorting the inbox: some categories are quick guesses.
                "inboxSettled" to settled,
                // The facts InboxClassifier weighs, so the category can be explained without re-deriving it.
                "inboxWhy" to mapOf(
                    "senderOnSpamList" to (!conversation.isGroup && spam.allowedEntry(sender) == null && spam.listedEntry(sender) != null),
                    "senderOnAllowList" to (spam.allowedEntry(sender) != null),
                    "isContact" to isContact,
                    "isGroup" to conversation.isGroup,
                    "userSent" to userSent,
                    "codeInLatestMessage" to (item.code != null),
                    "latestMessageHidden" to item.hidden,
                    "latestMessageCategory" to snippetCategory,
                ),
                "userSent" to userSent,
                "incomingCount" to (seen?.get(0) ?: 0),
                "outgoingCount" to (seen?.get(1) ?: 0),
                "pinned" to item.isPinned,
                "archived" to thread.archived,
                "muted" to item.isMuted,
                "blocked" to item.addresses.any(::isBlocked),
                "lastMessageMillis" to (item.latestMillis ?: conversation.dateMillis),
            )
        }
    }
}
