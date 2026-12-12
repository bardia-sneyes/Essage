package com.essage.app.screenshots

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import com.essage.app.conversation.ChipLabels
import com.essage.app.conversation.ConversationEntries
import com.essage.app.conversation.ConversationEntry
import com.essage.app.conversation.ConversationHeader
import com.essage.app.conversation.ConversationViewModel
import com.essage.app.conversation.ExtractionActions
import com.essage.app.inbox.InboxFilter
import com.essage.app.inbox.InboxItem
import com.essage.app.inbox.InboxUiState
import com.essage.core.data.ScheduledAttachment
import com.essage.core.data.ScheduledMessage
import com.essage.core.data.ScheduledState
import com.essage.core.intelligence.Intelligence
import com.essage.core.intelligence.MessageCategory
import com.essage.core.otp.OtpDetector
import com.essage.core.telephony.Attachment
import com.essage.core.telephony.Conversation
import com.essage.core.telephony.Direction
import com.essage.core.telephony.Message
import com.essage.core.telephony.MessageStatus
import com.essage.core.telephony.PendingMms
import com.essage.core.telephony.Recipient
import com.essage.core.telephony.SimCard
import java.time.LocalDateTime
import java.time.ZoneId

/** Fake data for the screenshot tests. Times are relative to the real clock, like the app's labels. */
object Fakes {
    val now: Long = System.currentTimeMillis()
    const val MINUTE = 60_000L
    const val HOUR = 60 * MINUTE
    const val DAY = 24 * HOUR

    fun person(name: String?, address: String) = Recipient(address = address, displayName = name, photoUri = null)

    private fun conversation(id: Long, recipients: List<Recipient>, snippet: String, ago: Long, unread: Int = 0) =
        Conversation(threadId = id, recipients = recipients, snippet = snippet, dateMillis = now - ago, unreadCount = unread)

    private fun item(
        conversation: Conversation,
        category: MessageCategory = MessageCategory.Personal,
        code: String? = null,
        pinned: Boolean = false,
        muted: Boolean = false,
    ) = InboxItem(conversation, code, category, isPinned = pinned, isMuted = muted)

    // Inbox ----------------------------------------------------------------------------------

    val inboxPinned = listOf(
        item(conversation(1, listOf(person("Mara Okafor", "+15551230001")), "Running 10 late, save me a seat", 4 * MINUTE, unread = 2), pinned = true),
        item(conversation(2, listOf(person("Dad", "+15551230002")), "Call me when you land", 3 * HOUR), pinned = true, muted = true),
    )

    val inboxItems = listOf(
        item(
            conversation(3, listOf(person(null, "GOOGLE")), "G-482913 is your Google verification code.", 1 * MINUTE, unread = 1),
            category = MessageCategory.Otp,
            code = "482913",
        ),
        item(
            conversation(
                4,
                listOf(person("Jonas", "+15551230004"), person("Ines", "+15551230005"), person("Theo", "+15551230006")),
                "Jonas: who's bringing the speaker?",
                25 * MINUTE,
                unread = 5,
            ),
        ),
        item(
            conversation(5, listOf(person(null, "+15559876543")), "Your parcel 1Z999AA10123456784 is out for delivery today", 2 * HOUR),
            category = MessageCategory.Delivery,
        ),
        item(
            conversation(6, listOf(person(null, "+447700900123")), "CONGRATULATIONS! You won a FREE cruise. Claim now at win-big.example", 5 * HOUR),
            category = MessageCategory.Spam,
        ),
        item(
            conversation(7, listOf(person(null, "BANK")), "Debit of $42.50 at COFFEE CO on card ending 1234", 1 * DAY),
            category = MessageCategory.Transaction,
        ),
        item(conversation(8, listOf(person("Priya Raman-Castellanos", "+15551230008")), "", 3 * DAY), muted = true),
        item(conversation(9, listOf(person("Sam", "+15551230009")), "ok see you then 👍", 9 * DAY)),
    )

    val inboxArchived = listOf(
        item(conversation(20, listOf(person("Old landlord", "+15551230020")), "Deposit returned, thanks for everything", 40 * DAY, unread = 1)),
        item(conversation(21, listOf(person(null, "PROMO")), "Last chance: 30% off everything this weekend", 12 * DAY), category = MessageCategory.Promotion),
    )

    val inboxPopulated = InboxUiState(
        loading = false,
        filter = InboxFilter.All,
        filters = listOf(
            InboxFilter.All,
            InboxFilter.Personal,
            InboxFilter.Codes,
            InboxFilter.Transactions,
            InboxFilter.Deliveries,
            InboxFilter.Spam,
        ),
        pinned = inboxPinned,
        items = inboxItems,
        archived = inboxArchived,
        now = now,
    )

    /** The Spam section: the texts themselves, with no "Likely spam" on every row. */
    val inboxSpam = inboxPopulated.copy(
        filter = InboxFilter.Spam,
        pinned = emptyList(),
        items = listOf(
            item(conversation(41, listOf(person(null, "+15551230041")), "You won a gift card! Claim it today", 5 * MINUTE, unread = 2), category = MessageCategory.Spam),
            item(conversation(42, listOf(person(null, "MEGADEALS")), "Everything must go: 70% off until midnight", 3 * HOUR), category = MessageCategory.Spam),
        ),
    )

    val inboxEmpty = InboxUiState(loading = false, now = now)
    val inboxLoading = InboxUiState(loading = true, now = now)

    val inboxPersian = InboxUiState(
        loading = false,
        filters = listOf(InboxFilter.All, InboxFilter.Personal, InboxFilter.Codes),
        pinned = listOf(
            item(conversation(31, listOf(person("مریم احمدی", "+989121230001")), "سلام! فردا ساعت ۵ می‌بینمت؟", 6 * MINUTE, unread = 2), pinned = true),
        ),
        items = listOf(
            item(
                conversation(32, listOf(person(null, "BANK-MELLAT")), "کد تایید شما: 731904 این کد را به کسی ندهید", 2 * MINUTE, unread = 1),
                category = MessageCategory.Otp,
                code = "731904",
            ),
            item(conversation(33, listOf(person("علی رضایی", "+989121230003")), "باشه، مرسی بابت همه چیز", 2 * HOUR)),
            item(
                conversation(
                    34,
                    listOf(person("سارا", "+989121230004"), person("نیما", "+989121230005"), person("Leila", "+989121230006")),
                    "نیما: کی کیک رو میاره؟",
                    1 * DAY,
                    unread = 3,
                ),
            ),
            item(conversation(35, listOf(person("مامان", "+989121230007")), "غذا گرم کردم، کی میای خونه؟", 2 * DAY), muted = true),
            item(conversation(36, listOf(person(null, "+98 935 123 4567")), "بسته شما فردا تحویل داده می‌شود", 3 * DAY)),
        ),
        archived = inboxArchived.take(1),
        now = now,
    )

    // SIMs -----------------------------------------------------------------------------------

    val twoSims = listOf(
        SimCard(subscriptionId = 1, slotIndex = 0, label = "Personal", number = "+15550001111", color = 0xFF2E7DFF.toInt()),
        SimCard(subscriptionId = 2, slotIndex = 1, label = "Work · Vodafone", number = "+15550002222", color = 0xFFFF6A00.toInt()),
    )

    // Conversation ---------------------------------------------------------------------------

    const val IMAGE_URI = "content://fake/picture/1"
    const val IMAGE_URI_2 = "content://fake/picture/2"
    const val IMAGE_URI_3 = "content://fake/picture/3"

    private var nextId = 100L

    fun message(
        body: String,
        ago: Long,
        direction: Direction = Direction.Incoming,
        status: MessageStatus = if (direction == Direction.Incoming) MessageStatus.Received else MessageStatus.Sent,
        address: String = "+15551230001",
        mms: Boolean = false,
        attachments: List<Attachment> = emptyList(),
        pending: PendingMms? = null,
        subscriptionId: Int = 1,
    ) = Message(
        id = nextId++,
        threadId = 1,
        address = address,
        body = body,
        dateMillis = now - ago,
        direction = direction,
        status = status,
        read = true,
        isMms = mms,
        subscriptionId = subscriptionId,
        attachments = attachments,
        pendingDownload = pending,
    )

    /** Oldest first, as the provider returns them. */
    val oneToOneMessages: List<Message> by lazy {
        val out = Direction.Outgoing
        listOf(
            message("Hey! Are we still on for Saturday?", 26 * HOUR),
            message("Yes! Brunch at 11, then the market", 26 * HOUR - 2 * MINUTE, out, MessageStatus.Delivered),
            message("Perfect. I booked the table for 3 people", 26 * HOUR - 3 * MINUTE),
            message(
                "Your Acme verification code is 739214. It expires in 10 minutes. Don't share it.",
                5 * HOUR,
                address = "+15551230001",
            ),
            message(
                "I paid $86.40 for the tickets. Your parcel 1Z999AA10123456784 ships tomorrow, " +
                    "details at https://track.example.com/p/8812. Meet on 14 March at 7pm?",
                3 * HOUR,
            ),
            message(
                "",
                2 * HOUR,
                mms = true,
                attachments = listOf(Attachment(IMAGE_URI, "image/jpeg", "market.jpg")),
            ),
            message("", 90 * MINUTE, mms = true, pending = PendingMms(sizeBytes = 312_000, expiresAtMillis = now + 3 * DAY, downloading = false)),
            message("Sending you the photos from last time", 40 * MINUTE, out, MessageStatus.Failed, subscriptionId = 2),
            message("Looks amazing, can't wait", 12 * MINUTE, out, MessageStatus.Delivered),
            message("Can you bring the blue umbrella? Thanks!", 3 * MINUTE),
        )
    }

    private fun entries(messages: List<Message>, header: ConversationHeader, chipLabels: ChipLabels = ChipLabels()): List<ConversationEntry> {
        val zone = ZoneId.systemDefault()
        val local = LocalDateTime.now()
        val labels = if (header.isGroup) ConversationViewModel.senderLabels(header.recipients) else null
        return ConversationEntries.build(
            messages = messages,
            detect = OtpDetector::detect,
            threshold = OtpDetector.POPUP_THRESHOLD,
            zone = zone,
            senderLabel = labels,
            extract = { Intelligence.extract(it.body, it.address) },
            chips = { message, found ->
                val sentAt = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(message.dateMillis), zone)
                ExtractionActions.chipsFor(found, message.body, header.title, local, zone, labels = chipLabels, sentAt = sentAt)
            },
        ).asReversed()
    }

    val oneToOneHeader = ConversationHeader(
        title = "Mara Okafor",
        subtitle = "+1 555-123-0001",
        addresses = listOf("+15551230001"),
        recipients = listOf(person("Mara Okafor", "+15551230001")),
    )

    val oneToOneEntries: List<ConversationEntry> by lazy { entries(oneToOneMessages, oneToOneHeader) }

    /** Every state of an outgoing text: delivered, not sent, waiting for service, sending. */
    val sendingEntries: List<ConversationEntry> by lazy {
        val out = Direction.Outgoing
        entries(
            listOf(
                message("Are we still on for tonight?", 20 * MINUTE),
                message("Yes, see you at 8", 15 * MINUTE, out, MessageStatus.Delivered),
                message("I'm running a bit late", 9 * MINUTE, out, MessageStatus.Failed),
                message("Leaving the station now", 4 * MINUTE, out, MessageStatus.Waiting),
                message("Order me a lemonade 🍋", 1 * MINUTE, out, MessageStatus.Sending),
            ),
            oneToOneHeader,
        )
    }

    val scheduled = listOf(
        ScheduledMessage(
            id = 1,
            addresses = listOf("+15551230001"),
            text = "Happy birthday!! 🎂 Hope it's a great one",
            attachments = emptyList(),
            sendAtMillis = now + 14 * HOUR,
            subscriptionId = -1,
            state = ScheduledState.Pending,
            createdAtMillis = now - HOUR,
            error = null,
        ),
    )

    val scheduledList = scheduled + listOf(
        ScheduledMessage(
            id = 2,
            addresses = listOf("+15551230004", "+15551230005"),
            text = "Reminder: rent is due Friday",
            attachments = listOf(ScheduledAttachment("file:///x.jpg", "image/jpeg", null)),
            sendAtMillis = now + 3 * DAY,
            subscriptionId = 2,
            state = ScheduledState.Pending,
            createdAtMillis = now - DAY,
            error = null,
        ),
        ScheduledMessage(
            id = 3,
            addresses = listOf("+15551230002"),
            text = "Landed safely",
            attachments = emptyList(),
            sendAtMillis = now - 2 * HOUR,
            subscriptionId = -1,
            state = ScheduledState.Failed,
            createdAtMillis = now - DAY,
            error = "No service",
        ),
        ScheduledMessage(
            id = 4,
            addresses = listOf("+15551230009"),
            text = "Good morning! Don't forget the meeting at 9",
            attachments = emptyList(),
            sendAtMillis = now - 2 * DAY,
            subscriptionId = -1,
            state = ScheduledState.Missed,
            createdAtMillis = now - 3 * DAY,
            error = null,
        ),
    )

    val scheduledLabels = mapOf(
        "+15551230001" to "Mara Okafor",
        "+15551230004" to "Jonas",
        "+15551230005" to "Ines",
        "+15551230002" to "Dad",
    )

    val summaryMessages by lazy { oneToOneMessages }

    // Group ---------------------------------------------------------------------------------

    val groupHeader = ConversationHeader(
        title = "Jonas, Ines, Theo",
        subtitle = "3 people",
        addresses = listOf("+15551230004", "+15551230005", "+15551230006"),
        recipients = listOf(
            person("Jonas", "+15551230004"),
            person("Ines", "+15551230005"),
            person("Theo", "+15551230006"),
        ),
    )

    val groupEntries: List<ConversationEntry> by lazy {
        val out = Direction.Outgoing
        entries(
            listOf(
                message("Who's in for the lake on Sunday?", 5 * HOUR, address = "+15551230004", mms = true),
                message("Me! I can drive two people", 5 * HOUR - MINUTE, address = "+15551230005", mms = true),
                message("I'll bring snacks", 5 * HOUR - 2 * MINUTE, address = "+15551230005", mms = true),
                message("Count me in 🙌", 4 * HOUR, out, MessageStatus.Delivered, mms = true),
                message(
                    "",
                    2 * HOUR,
                    address = "+15551230006",
                    mms = true,
                    attachments = listOf(Attachment(IMAGE_URI_2, "image/jpeg", "lake.jpg")),
                ),
                message("That's the spot. Parking is at the north entrance", 2 * HOUR - MINUTE, address = "+15551230006", mms = true),
                message("who's bringing the speaker?", 25 * MINUTE, address = "+15551230004", mms = true),
            ),
            groupHeader,
        )
    }

    // Persian conversation ------------------------------------------------------------------

    val persianHeader = ConversationHeader(
        title = "مریم احمدی",
        subtitle = "+98 912 123 0001",
        addresses = listOf("+989121230001"),
        recipients = listOf(person("مریم احمدی", "+989121230001")),
    )

    val persianEntries: List<ConversationEntry> get() {
        val out = Direction.Outgoing
        return entries(
            listOf(
                message("سلام! حالت چطوره؟", 3 * HOUR, address = "+989121230001"),
                message("خوبم مرسی، تو چطوری؟", 3 * HOUR - MINUTE, out, MessageStatus.Delivered),
                message("کد تایید شما 731904 است. این کد را به کسی ندهید.", 2 * HOUR, address = "BANK-MELLAT"),
                message("فردا ساعت ۵ عصر کافه همیشگی می‌بینمت؟", 20 * MINUTE, address = "+989121230001"),
                message("آره حتما! Let's meet at 5", 5 * MINUTE, out, MessageStatus.Sent),
            ),
            persianHeader,
            ChipLabels.localized(),
        )
    }

    /** Persian and English side by side, emoji and punctuation at the ends: each runs its own way. */
    val mixedEntries: List<ConversationEntry> by lazy {
        val out = Direction.Outgoing
        entries(
            listOf(
                message("هنوز سر کاری؟", 40 * MINUTE, address = "+989121230001"),
                message("کی میرسی؟", 39 * MINUTE, address = "+989121230001"),
                message("امشب تا دیروقت کار دارم فردا حرف بزنیم 😬", 30 * MINUTE, out, MessageStatus.Delivered),
                message("Can you bring the blue umbrella? Thanks!", 20 * MINUTE, address = "+989121230001"),
                message("من تا یه ساعت دیگه آزادم، اگه خواستی یه زنگ بزن؟ ساعت 5 خوبه!", 10 * MINUTE, out, MessageStatus.Sent),
            ),
            persianHeader,
        )
    }

    val bankHeader = ConversationHeader(
        title = "+989999920000",
        subtitle = "",
        addresses = listOf("+989999920000"),
        recipients = listOf(person("+989999920000", "+989999920000")),
    )

    /** Bank texts: amounts, balances and their own timestamps, none worth a chip. */
    val bankEntries: List<ConversationEntry> by lazy {
        fun clock(ago: Long) = java.time.Instant.ofEpochMilli(now - ago).atZone(ZoneId.systemDefault()).toLocalTime()
        val first = clock(70 * MINUTE)
        val second = clock(10 * MINUTE)
        val bank = "+989999920000"
        entries(
            listOf(
                message(
                    "بانک سامان\nبرداشت مبلغ 100,000 خرید کالا\nمانده 64,318,250\n1405/7/23\n" +
                        "%02d:%02d:%02d".format(first.hour, first.minute, first.second),
                    70 * MINUTE, address = bank,
                ),
                message(
                    "بانک سامان\nواریز مبلغ  50,000,000ریال\nبه 123-456-7890123-1\nمانده 114,318,250\n1405/7/23\n" +
                        "%02d:%02d".format(second.hour, second.minute),
                    10 * MINUTE, address = bank,
                ),
                message("Dinner tomorrow at 8? Table for 2", 5 * MINUTE, address = bank),
            ),
            bankHeader,
        )
    }

    // Reactions: tapback texts fold onto their bubbles --------------------------------------

    val reactionEntries: List<ConversationEntry> by lazy {
        val out = Direction.Outgoing
        entries(
            listOf(
                message("Are we still on for dinner at 8?", 50 * MINUTE),
                message("Yes! Booked the corner table", 46 * MINUTE, out, MessageStatus.Delivered),
                message("Liked \u201cYes! Booked the corner table\u201d", 44 * MINUTE),
                message("Perfect. I'll bring the wine", 40 * MINUTE),
                message("\uD83D\uDE02 to \u201cPerfect. I'll bring the wine\u201d", 38 * MINUTE, out, MessageStatus.Delivered),
                message("Loved \u201cYes! Booked the corner table\u201d", 30 * MINUTE),
                message("Emphasized \u201cSee you there, don't be late\u201d", 20 * MINUTE),
            ),
            oneToOneHeader,
        )
    }

    val persianReactionEntries: List<ConversationEntry> get() {
        val out = Direction.Outgoing
        return entries(
            listOf(
                message("سلام! فردا ساعت ۵ عصر کافه همیشگی؟", 3 * HOUR, address = "+989121230001"),
                message("آره حتما! می‌بینمت", 3 * HOUR - MINUTE, out, MessageStatus.Delivered),
                message("Liked \u201cآره حتما! می‌بینمت\u201d", 2 * HOUR, address = "+989121230001"),
                message("Reacted \u2764\uFE0F to \u201cآره حتما! می‌بینمت\u201d", 100 * MINUTE, address = "+989121230001"),
                message("Reacted \uD83D\uDE02 to \u201cسلام! فردا ساعت ۵ عصر کافه همیشگی؟\u201d", 90 * MINUTE, out, MessageStatus.Delivered),
            ),
            persianHeader,
            ChipLabels.localized(),
        )
    }

    // Search --------------------------------------------------------------------------------

    /** A test picture: diagonal gradient with hard bands, so cropping and scaling are visible. */
    fun picture(seed: Int = 0, width: Int = 800, height: Int = 600): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val palettes = listOf(
            intArrayOf(0xFF0F4C5C.toInt(), 0xFFE36414.toInt()),
            intArrayOf(0xFF3A0CA3.toInt(), 0xFF4CC9F0.toInt()),
            intArrayOf(0xFF2D6A4F.toInt(), 0xFFD8F3DC.toInt()),
        )
        val colors = palettes[seed % palettes.size]
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(0f, 0f, width.toFloat(), height.toFloat(), colors[0], colors[1], Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.shader = null
        paint.color = 0x55FFFFFF
        for (i in 0 until 6) {
            val y = height * (i + 1) / 7f
            canvas.drawRect(0f, y, width.toFloat(), y + height / 40f, paint)
        }
        paint.color = 0xFFFFD60A.toInt()
        canvas.drawCircle(width * 0.72f, height * 0.32f, height * 0.14f, paint)
        return bitmap
    }
}
