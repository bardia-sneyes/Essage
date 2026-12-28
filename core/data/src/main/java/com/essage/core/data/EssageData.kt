package com.essage.core.data

import android.content.Context
import android.util.Log
import com.essage.core.telephony.Telephony
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Entry point of core:data: local state the system provider has no place for (pinned, archived,
 * muted conversations; locally blocked senders; spam lists; scheduled messages) and backup / restore.
 * One instance per process; [create] is cheap and safe from any thread (nothing is read from
 * disk until first use).
 */
class EssageData private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val database = DataDatabase(appContext)
    private val telephony: () -> Telephony = { Telephony.create(appContext) }

    /** Background work that must outlive a screen (receivers, start-up re-arm). */
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val spamImpl = SqlSpamLists(database)
    private val prefsImpl = SqlConversationPrefs(
        database,
        // Hidden spam arriving in an archived thread leaves it archived.
        wakes = { waking -> ArchiveWake.wakes(telephony().repository, spamImpl.filter(), waking) },
    )
    private val blockingImpl = SystemBlocking(appContext, database)
    private val otpRulesImpl = SqlOtpRules(database)
    private val moneyImpl = SqlMoney(database)

    val conversations: ConversationPrefs get() = prefsImpl

    val blocking: Blocking get() = blockingImpl

    /** Spam words, spam senders and the "not spam" list. */
    val spam: SpamLists get() = spamImpl

    /** What the user said about each sender's one-time codes. */
    val otpRules: OtpSenderRules get() = otpRulesImpl

    /** Labels on bank movements, business accounts and the user's own categories. */
    val money: MoneyStore get() = moneyImpl

    /** Unsent composer text per conversation. */
    val drafts: Drafts = SqlDrafts(database)

    /** Messages the user starred. */
    val starred: StarredMessages = SqlStarredMessages(database)

    val scheduled: ScheduledMessages = AlarmScheduledMessages(appContext, database, telephony)

    val backup: Backup = ProviderBackup(
        appContext, prefsImpl, blockingImpl, spamImpl, telephony,
        stores = BackupStores(drafts, scheduled, otpRulesImpl, database, moneyImpl),
    )

    companion object {
        @Volatile private var instance: EssageData? = null

        fun create(context: Context): EssageData =
            instance ?: synchronized(this) {
                instance ?: EssageData(context).also { data ->
                    instance = data
                    // Alarms are lost on force-stop and some OEM "cleanups"; make sure the next
                    // scheduled message has one, and catch up on anything overdue.
                    data.scope.launch {
                        try {
                            data.scheduled.rearm()
                        } catch (e: Exception) {
                            Log.e(TAG, "Initial re-arm failed", e)
                        }
                    }
                }
            }
    }
}
