package com.essage.app.receiver

import kotlinx.coroutines.launch
import com.essage.app.inbox.InboxClassifier
import com.essage.app.widget.EssageWidget
import android.app.KeyguardManager
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import com.essage.app.ActiveConversation
import com.essage.app.EssageApp
import com.essage.app.bank.MoneyCard
import com.essage.app.bank.OvernightDeposits
import com.essage.app.notifications.CodePrivacy
import com.essage.app.notifications.ConversationIds
import com.essage.app.notifications.PendingMmsDownloads
import com.essage.app.otp.OtpOverlay
import com.essage.app.otp.PopupLog
import com.essage.app.util.copySensitive
import com.essage.core.intelligence.AdsFilter
import com.essage.core.intelligence.BankCode
import com.essage.core.intelligence.BankMovement
import com.essage.core.intelligence.BankText
import com.essage.core.intelligence.Intelligence
import com.essage.core.intelligence.MessageCategory
import com.essage.core.intelligence.MessageInput
import com.essage.core.otp.OtpDetector
import com.essage.core.otp.OtpMatch
import com.essage.core.telephony.IncomingSms
import com.essage.core.telephony.Direction
import com.essage.core.telephony.MessageStatus
import com.essage.core.telephony.Message
import com.essage.core.telephony.SentMessage
import kotlinx.coroutines.flow.first
import com.essage.core.telephony.WaitingMms
import com.essage.core.telephony.Brand
import com.essage.core.telephony.Recipient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger

/**
 * What happens after a text is stored: OTP popup, code notification or message notification.
 *
 * A text with a one-time code gets one alert: the popup when it shows (screen on and unlocked),
 * otherwise the code notification. A popup that can't show in time (an app in front hides
 * popups) is dropped, and the code notification alerts then. With the popup up the code notification is still posted, silently, so the code
 * stays in the shade after the popup goes.
 *
 * Muted threads: no message notification at all. A one-time code is still surfaced (it is
 * time-critical and the user asked for it): the popup shows as usual and the code notification
 * is posted silently.
 *
 * Spam (by the rules or the user's spam lists): no notification and no popup, unless
 * "Notify for spam" is on; then it is an ordinary message notification.
 *
 * "Hide each message" (Settings > Spam filters): a text with a filtered word or phrase is hidden
 * from its conversation, so it never notifies (whatever "Notify for spam" says) and is marked read
 * at once, leaving no unread badge behind.
 */
class IncomingMessageHandler(private val app: EssageApp) {

    suspend fun handle(sms: IncomingSms) {
        try {
            // A picture the user asked for has arrived: its "tap to download" notice is done.
            if (sms.isMms) PendingMmsDownloads.landed(sms.threadId).forEach { app.notifier.cancel(it.tag, it.id) }
            notify(sms)
            app.money.arrived(sms)
        } finally {
            // The widget shows the new thread (or code) whatever happened. After the alert:
            // drawing it competes with the popup for a cold process's first second.
            app.appScope.launch { EssageWidget.refresh(app) }
        }
    }

    private suspend fun notify(sms: IncomingSms) {
        val sender = try {
            app.telephony.repository.recipient(sms.address)
        } catch (e: Exception) {
            Log.w(TAG, "Contact lookup failed", e)
            Recipient(sms.address, displayName = null, photoUri = null)
        }
        if (hides(sms.body, sms.address, sms.dateMillis, sender, sms.threadId)) {
            markRead(sms.messageId, sms.isMms)
            return
        }
        // Spam (the rules or the user's spam lists) arrives silently unless the user asked otherwise.
        // A real one-time code is never spam unless its sender is on the spam numbers list.
        val spam = isSpam(sms.body, sms.address, sms.dateMillis, sender)
        if (spam && !app.settings.current.notifySpam) return
        // A Class 0 ("flash") text is meant to be read at once: shown in full, whatever mute or an
        // open thread would say about an ordinary text. Spam stays silent like any other text, so a
        // spammer can't use class 0 to get past the spam lists. Blocked senders never get this far
        // (SmsDeliverReceiver drops them before storing).
        if (sms.isFlash) {
            app.notifier.showFlash(sms, sender)
            return
        }
        val code = if (spam) null else detectCode(sms)
        val bankText = if (spam) null else bankText(sms)
        val onScreen = ActiveConversation.isShowing(sms.threadId)
        val muted = isMuted(sms)

        if (code == null) {
            if (onScreen || muted) return
            val movement = bankText as? BankMovement
            if (movement == null) app.notifier.showMessage(sms, sender, groupTitle(sms.threadId)) else notifyMovement(sms, sender, movement)
            return
        }

        val settings = app.settings.current
        val privacy = CodePrivacy.of(settings.notificationPreview, settings.appLock, settings.otpHideOnLockScreen)
        // The popup can be dropped as unseen before or after the quiet notification goes out (a cold
        // process on a slow phone can take longer than the popup's 2.5 s check). Whichever side
        // comes second sends the alerting copy, so the code is never left without an alert.
        val alert = AtomicInteger(ALERT_PENDING)
        fun realert() = app.notifier.showCode(
            sms = sms,
            sender = sender,
            code = code.code,
            silent = false,
            privacy = privacy,
            realert = true,
        )
        // Only when the bank's text and the code detector agree on the code.
        val bankCode = (bankText as? BankCode)?.takeIf { it.code == code.code }
        val popup = withContext(Dispatchers.Main) {
            val wanted = settings.otpOverlay && Settings.canDrawOverlays(app)
            // Foreground priority for the popup's whole life: let go after its first frame, and
            // One UI may freeze Essage before the card has animated in or can take a tap.
            val boost = if (wanted) IncomingBoost.hold(app) else null
            val shown = wanted &&
                OtpOverlay.show(
                    app, sender.label, code.code,
                    alreadyCopied = settings.otpAutoCopy,
                    address = sms.address,
                    body = sms.body,
                    payment = bankCode?.let { app.bankCards.payment(sms, it) },
                    bank = bankCode?.let { app.bankCards.face(it.bank, sender) },
                    // Some apps (banking, payments) hide every other app's popups, and Android
                    // shows the popup only once the user leaves them, long after the code came.
                    // Then the popup is dropped and the notification alerts instead.
                    onUnseen = {
                        if (alert.getAndSet(ALERT_UNSEEN) == ALERT_QUIET && !muted) realert()
                    },
                    onGone = { IncomingBoost.release(boost) },
                )
            if (wanted && !shown) IncomingBoost.release(boost)
            if (!wanted) PopupLog.add(app, "Code text, no popup (popup off or not allowed)")
            // After the popup is on its way: the clipboard is a round trip to the system.
            if (settings.otpAutoCopy) copySensitive(app, code.code)
            shown
        }
        if (!onScreen) {
            // With the popup up the card is the alert, and the notification only waits in the
            // shade: two cards dropping down at once read as two messages.
            val forPopup = popup && userCanSeePopup()
            app.notifier.showCode(
                sms = sms,
                sender = sender,
                code = code.code,
                silent = muted || forPopup,
                privacy = privacy,
            )
            // The popup was already dropped while the quiet copy was being posted: alert now.
            if (forPopup && !alert.compareAndSet(ALERT_PENDING, ALERT_QUIET) && !muted) realert()
            if (popup && !forPopup) PopupLog.add(app, "Screen off or locked: notification alerts")
        }
    }

    /**
     * Money in or out, from a bank Essage can read ([com.essage.app.bank.BankCards]). Like a code it
     * alerts once: the popup when the user can see one, with the ordinary notification waiting
     * silently in the shade, otherwise that notification. At night on a locked phone a deposit is
     * silent, and is shown with the others at the next unlock ([OvernightDeposits]).
     */
    private suspend fun notifyMovement(sms: IncomingSms, sender: Recipient, movement: BankMovement) {
        val title = groupTitle(sms.threadId)
        val card = try {
            app.bankCards.card(sms, movement, sender)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not make a bank card", e)
            null
        }
        // The payment went through: its code is spent.
        card?.codeMessageId?.let { app.notifier.cancel(ConversationIds.codeTag(false), it.toInt()) }
        val possible = card != null && Settings.canDrawOverlays(app)
        if (!possible || !userCanSeePopup()) {
            val night = possible && OvernightDeposits.isNight(System.currentTimeMillis())
            val moved = card is MoneyCard.Moved
            val keep = night && movement.incoming && !moved
            if (keep) OvernightDeposits.add(app, sms.messageId)
            // Paid with the phone in a pocket: asked at the unlock what it was for.
            val ask = (card as? MoneyCard.Movement)?.takeUnless { it.incoming }?.ask
            if (possible && ask != null && ask.chosen == null) OvernightDeposits.addPayment(app, sms.messageId)
            // Both banks tell about a move between the user's own accounts: one sound is enough.
            app.notifier.showMessage(sms, sender, title, silent = keep || (moved && !night))
            return
        }
        // As for a code: whichever of the dropped popup and the quiet notification comes second alerts.
        val alert = AtomicInteger(ALERT_PENDING)
        fun realert() {
            if (!ActiveConversation.isShowing(sms.threadId)) app.notifier.showMessage(sms, sender, title, realert = true)
        }
        val popup = withContext(Dispatchers.Main) {
            val codeOnScreen = card.codeMessageId?.let(OtpOverlay::showsCodeOf) == true
            if (!app.bankCards.popsUp(card, codeOnScreen)) return@withContext false
            val boost = IncomingBoost.hold(app) { sms.address }
            val shown = OtpOverlay.showMoney(
                app,
                card,
                onUnseen = { if (alert.getAndSet(ALERT_UNSEEN) == ALERT_QUIET) realert() },
                onGone = { IncomingBoost.release(boost) },
            )
            if (!shown) IncomingBoost.release(boost)
            shown
        }
        app.notifier.showMessage(sms, sender, title, silent = popup)
        if (popup && !alert.compareAndSet(ALERT_PENDING, ALERT_QUIET)) realert()
    }

    private fun bankText(sms: IncomingSms): BankText? = try {
        app.bankCards.read(sms)
    } catch (e: Exception) {
        Log.w(TAG, "Could not read a bank's text", e)
        null
    }

    /**
     * An MMS that waits for a tap to download (auto-download off). Same rules as a text: spam
     * (judged on the sender and subject, the only things known yet) and muted threads stay quiet,
     * and nothing shows while the thread is on screen, where its Download button already is.
     */
    suspend fun handleWaitingMms(mms: WaitingMms) {
        // A download the user started from the notification came back as waiting again: say so, and
        // the notification below is their way to retry.
        if (PendingMmsDownloads.failed(mms.messageId)) PendingMmsDownloads.showRetryMessage(app)
        val sender = try {
            app.telephony.repository.recipient(mms.address)
        } catch (e: Exception) {
            Log.w(TAG, "Contact lookup failed", e)
            Recipient(mms.address, displayName = null, photoUri = null)
        }
        if (hides(mms.subject.orEmpty(), mms.address, mms.dateMillis, sender, mms.threadId)) {
            markRead(mms.messageId, isMms = true)
            return
        }
        val spam = isSpam(mms.subject.orEmpty(), mms.address, mms.dateMillis, sender)
        if (spam && !app.settings.current.notifySpam) return
        if (ActiveConversation.isShowing(mms.threadId)) return
        if (isMuted(mms.threadId, mms.address)) return
        app.notifier.showWaitingMms(mms, sender)
    }

    /** A message failed after the user left it: say so, unless its conversation is on screen. */
    suspend fun handleNotSent(message: SentMessage) {
        if (ActiveConversation.isShowing(message.threadId)) return
        var brand: Brand? = null
        val label = try {
            val conversation = app.telephony.repository.conversation(message.threadId)
            brand = conversation?.brand
            app.data.conversations.nameOf(message.threadId) ?: conversation?.title
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not name the thread of an unsent message", e)
            null
        } ?: return
        app.notifier.showNotSent(message.threadId, label, message.body, message.dateMillis, brand)
    }

    /**
     * A text went out: the thread's "Not sent" card goes once nothing it stood for is still not
     * sent (retried, or a late "sent" after a timeout).
     */
    suspend fun handleSent(message: SentMessage) {
        val since = app.notifier.notSentSince(message.threadId) ?: return
        val messages = try {
            app.telephony.repository.messages(message.threadId).first()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not read the thread of a sent message", e)
            return
        }
        if (!stillNotSent(messages, since)) app.notifier.cancelNotSent(message.threadId)
    }

    /**
     * A popup is drawn over apps, not over the lock screen or a dark screen; there the
     * notification has to alert.
     */
    private fun userCanSeePopup(): Boolean {
        val power = app.getSystemService(PowerManager::class.java)
        val keyguard = app.getSystemService(KeyguardManager::class.java)
        return power?.isInteractive != false && keyguard?.isKeyguardLocked != true
    }

    private suspend fun isMuted(sms: IncomingSms): Boolean = isMuted(sms.threadId, sms.address)

    /** A group's name, or its members' names when it has none, so it never reads as one sender's chat. */
    private suspend fun groupTitle(threadId: Long): String? {
        try {
            app.data.conversations.nameOf(threadId)?.let { return it }
        } catch (e: Exception) {
            Log.w(TAG, "Name lookup failed", e)
        }
        return try {
            app.telephony.repository.conversation(threadId)?.takeIf { it.isGroup }?.membersTitle
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Group lookup failed", e)
            null
        }
    }

    private suspend fun isMuted(threadId: Long, address: String): Boolean = try {
        // The members decide how a re-created thread is matched: a group is not its sender's 1:1.
        val recipients = try {
            app.telephony.repository.conversation(threadId)?.recipients?.map { it.address }
        } catch (e: Exception) {
            Log.w(TAG, "Recipient lookup failed", e)
            null
        }
        app.data.conversations.isMuted(threadId, address, recipients = recipients)
    } catch (e: Exception) {
        Log.w(TAG, "Mute check failed", e)
        false
    }

    private fun input(body: String, address: String, dateMillis: Long, sender: Recipient) = MessageInput(
        body = body,
        sender = address,
        senderIsContact = sender.displayName != null,
        timestampMillis = dateMillis,
    )

    /**
     * [body] is hidden on its own: "Hide each message" is on and it has a filtered word or phrase,
     * or the ad filter takes it for an ad. The ad filter first looks into the thread: it never hides
     * a text where the user has written, and (Balanced) not one from a service the user uses.
     */
    private suspend fun hides(body: String, address: String, dateMillis: Long, sender: Recipient, threadId: Long): Boolean = try {
        val filter = app.data.spam.filter()
        if (body.isBlank() || !filter.hidesAnything) {
            false
        } else {
            val history = if (filter.options.ads == AdsFilter.Off || sender.displayName != null) {
                null
            } else {
                // If the thread can't be read, nothing is hidden (see the catch below).
                val sample = app.telephony.repository.threadSample(threadId, InboxClassifier.RECENT)
                InboxClassifier.history(filter, sample, address)
            }
            filter.hides(input(body, address, dateMillis, sender).copy(history = history))
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        Log.w(TAG, "Spam check failed", e)
        false
    }

    private suspend fun markRead(id: Long, isMms: Boolean) {
        try {
            app.telephony.repository.markMessageRead(id, isMms)
        } catch (e: Exception) {
            Log.w(TAG, "Could not mark a hidden message read", e)
        }
    }

    private fun isSpam(body: String, address: String, dateMillis: Long, sender: Recipient): Boolean = try {
        Intelligence.categorize(input(body, address, dateMillis, sender)).category == MessageCategory.Spam
    } catch (e: Exception) {
        Log.w(TAG, "Spam check failed", e)
        false
    }

    private fun detectCode(sms: IncomingSms): OtpMatch? = try {
        val rule = app.data.otpRules.current().ruleFor(sms.address)
        OtpDetector.detect(sms.body, sms.address, rule)?.takeIf { it.confidence >= OtpDetector.POPUP_THRESHOLD }
    } catch (e: Exception) {
        Log.w(TAG, "OTP detection failed", e)
        null
    }

    private companion object {
        const val TAG = "IncomingMessage"

        // Where a code's alert stands: neither side done, quiet copy posted, popup dropped unseen.
        const val ALERT_PENDING = 0
        const val ALERT_QUIET = 1
        const val ALERT_UNSEEN = 2
    }
}

/** Whether an outgoing message dated [sinceMillis] or later is still not sent. */
internal fun stillNotSent(messages: List<Message>, sinceMillis: Long): Boolean = messages.any {
    it.direction == Direction.Outgoing && it.status == MessageStatus.Failed && it.dateMillis >= sinceMillis
}
