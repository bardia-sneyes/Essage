package com.essage.core.agents

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.util.UUID

/** What the add / edit agent screen saves. */
data class AgentDraft(
    val name: String,
    val kind: AgentKind,
    val baseUrl: String,
    val model: String = "",
    val systemPrompt: String = "",
)

/**
 * Agents and their chats, in Essage's own database (`agents.db`); nothing here touches the SMS
 * provider. Tokens are sealed by [secrets] before they are written. Every read flow re-queries
 * when anything changes: a chat holds hundreds of rows at most.
 */
class AgentStore(
    context: Context,
    private val secrets: SecretBox,
    private val clock: () -> Long = System::currentTimeMillis,
    name: String? = DB_NAME,
) {
    private val db = Helper(context.applicationContext, name)
    private val version = MutableStateFlow(0L)

    private fun changed() {
        version.value = version.value + 1
    }

    // ---- Agents -------------------------------------------------------------------------------

    fun agents(): Flow<List<Agent>> = version.map { readAgents() }.distinctUntilChanged().flowOn(Dispatchers.IO)

    fun agentFlow(id: Long): Flow<Agent?> = version.map { agent(id) }.distinctUntilChanged().flowOn(Dispatchers.IO)

    fun agent(id: Long): Agent? = db.readableDatabase.query(
        A.TABLE, null, "${A.ID} = ?", arrayOf(id.toString()), null, null, null,
    ).use { c -> if (c.moveToFirst()) c.toAgent() else null }

    fun readAgents(): List<Agent> = db.readableDatabase.query(
        A.TABLE, null, null, null, null, null, "${A.CREATED_AT} ASC",
    ).use { c -> buildList { while (c.moveToNext()) add(c.toAgent()) } }

    fun token(id: Long): String? = db.readableDatabase.query(
        A.TABLE, arrayOf(A.TOKEN), "${A.ID} = ?", arrayOf(id.toString()), null, null, null,
    ).use { c ->
        if (!c.moveToFirst() || c.isNull(0)) return null
        secrets.open(c.getBlob(0))
    }

    fun add(draft: AgentDraft, token: String?): Long {
        val values = draftValues(draft).apply {
            put(A.TOKEN, token?.takeIf { it.isNotBlank() }?.let { secrets.seal(it.trim()) })
            put(A.SESSION_ID, newSessionId())
            put(A.CREATED_AT, clock())
            put(A.READ_UP_TO, 0L)
            put(A.EVENT_CURSOR, 0L)
            put(A.MUTED, 0)
            put(A.PINNED, 0)
        }
        return db.writableDatabase.insertOrThrow(A.TABLE, null, values).also { changed() }
    }

    /** [token] null keeps the stored one; blank removes it. */
    fun update(id: Long, draft: AgentDraft, token: String?) {
        val before = agent(id) ?: return
        val values = draftValues(draft)
        if (token != null) values.put(A.TOKEN, token.takeIf { it.isNotBlank() }?.let { secrets.seal(it.trim()) })
        // A different server is a different conversation partner: its stream starts over.
        if (before.baseUrl != draft.baseUrl || before.kind != draft.kind) values.put(A.EVENT_CURSOR, 0L)
        db.writableDatabase.update(A.TABLE, values, "${A.ID} = ?", arrayOf(id.toString()))
        changed()
    }

    fun delete(id: Long) {
        db.writableDatabase.transaction {
            delete(M.TABLE, "${M.AGENT_ID} = ?", arrayOf(id.toString()))
            delete(A.TABLE, "${A.ID} = ?", arrayOf(id.toString()))
        }
        changed()
    }

    fun setMuted(id: Long, muted: Boolean) = setFlag(id, A.MUTED, muted)

    fun setPinned(id: Long, pinned: Boolean) = setFlag(id, A.PINNED, pinned)

    private fun setFlag(id: Long, column: String, on: Boolean) {
        db.writableDatabase.update(A.TABLE, ContentValues().apply { put(column, if (on) 1 else 0) }, "${A.ID} = ?", arrayOf(id.toString()))
        changed()
    }

    fun markRead(id: Long) {
        val latest = db.readableDatabase.rawQuery(
            "SELECT MAX(${M.ID}) FROM ${M.TABLE} WHERE ${M.AGENT_ID} = ?",
            arrayOf(id.toString()),
        ).use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else 0L }
        val updated = db.writableDatabase.update(
            A.TABLE,
            ContentValues().apply { put(A.READ_UP_TO, latest) },
            "${A.ID} = ? AND ${A.READ_UP_TO} < ?",
            arrayOf(id.toString(), latest.toString()),
        )
        if (updated > 0) changed()
    }

    /** Remembers how far the Claude Code event stream has been read. Doesn't wake readers. */
    fun setCursor(id: Long, seq: Long) {
        db.writableDatabase.update(
            A.TABLE,
            ContentValues().apply { put(A.EVENT_CURSOR, seq) },
            "${A.ID} = ? AND ${A.EVENT_CURSOR} < ?",
            arrayOf(id.toString(), seq.toString()),
        )
    }

    /**
     * Starts a new session: the agent forgets the chat so far (stateless agents get no history
     * from before this point; OpenClaw gets a new session key). The old messages stay, under a divider.
     */
    fun newSession(id: Long): String {
        val session = newSessionId()
        db.writableDatabase.transaction {
            update(A.TABLE, ContentValues().apply { put(A.SESSION_ID, session) }, "${A.ID} = ?", arrayOf(id.toString()))
            insertOrThrow(M.TABLE, null, messageValues(id, Role.SessionStart, "", MessageState.Done, session, null))
        }
        changed()
        return session
    }

    /** Deletes every message of [id]'s chat and starts a new session. */
    fun clear(id: Long) {
        db.writableDatabase.transaction {
            delete(M.TABLE, "${M.AGENT_ID} = ?", arrayOf(id.toString()))
            update(A.TABLE, ContentValues().apply { put(A.SESSION_ID, newSessionId()) }, "${A.ID} = ?", arrayOf(id.toString()))
        }
        changed()
    }

    // ---- Messages -----------------------------------------------------------------------------

    fun messages(agentId: Long): Flow<List<AgentMessage>> =
        version.map { readMessages(agentId) }.distinctUntilChanged().flowOn(Dispatchers.IO)

    fun readMessages(agentId: Long): List<AgentMessage> = db.readableDatabase.query(
        M.TABLE, null, "${M.AGENT_ID} = ?", arrayOf(agentId.toString()), null, null, "${M.ID} ASC",
    ).use { c -> buildList { while (c.moveToNext()) add(c.toMessage()) } }

    fun message(id: Long): AgentMessage? = db.readableDatabase.query(
        M.TABLE, null, "${M.ID} = ?", arrayOf(id.toString()), null, null, null,
    ).use { c -> if (c.moveToFirst()) c.toMessage() else null }

    /** Every agent with its latest message and unread count, for the inbox. */
    fun threads(): Flow<List<AgentThread>> = version.map {
        readAgents().map { agent ->
            AgentThread(agent = agent, last = lastShown(agent.id), unread = unread(agent))
        }
    }.distinctUntilChanged().flowOn(Dispatchers.IO)

    private fun lastShown(agentId: Long): AgentMessage? = db.readableDatabase.query(
        M.TABLE, null,
        "${M.AGENT_ID} = ? AND ${M.ROLE} IN (?, ?, ?)",
        arrayOf(agentId.toString(), Role.User.name, Role.Assistant.name, Role.Permission.name),
        null, null, "${M.ID} DESC", "1",
    ).use { c -> if (c.moveToFirst()) c.toMessage() else null }

    private fun unread(agent: Agent): Int = db.readableDatabase.rawQuery(
        "SELECT COUNT(*) FROM ${M.TABLE} WHERE ${M.AGENT_ID} = ? AND ${M.ID} > ? AND ${M.ROLE} IN (?, ?) AND ${M.STATE} != ?",
        arrayOf(agent.id.toString(), agent.readUpTo.toString(), Role.Assistant.name, Role.Permission.name, MessageState.Pending.name),
    ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    fun insert(
        agentId: Long,
        role: Role,
        text: String,
        state: MessageState,
        remoteId: String? = null,
        permission: PermissionRequest? = null,
        createdAt: Long = clock(),
    ): Long {
        val session = agent(agentId)?.sessionId.orEmpty()
        val values = messageValues(agentId, role, text, state, session, remoteId, createdAt).apply {
            if (permission != null) {
                put(M.PERM_REQUEST, permission.requestId)
                put(M.PERM_TOOL, permission.toolName)
                put(M.PERM_DESCRIPTION, permission.description)
                put(M.PERM_PREVIEW, permission.inputPreview)
                put(M.PERM_DECISION, permission.decision?.name)
            }
        }
        return db.writableDatabase.insertOrThrow(M.TABLE, null, values).also { changed() }
    }

    /**
     * [insert] unless a message with [remoteId] is already in [agentId]'s chat (the event stream
     * replays after a reconnect). Returns the new row id, or null for a duplicate.
     */
    fun insertOnce(
        agentId: Long,
        role: Role,
        text: String,
        remoteId: String,
        permission: PermissionRequest? = null,
        createdAt: Long = clock(),
    ): Long? {
        if (findRemote(agentId, remoteId) != null) return null
        return insert(agentId, role, text, MessageState.Done, remoteId, permission, createdAt)
    }

    fun findRemote(agentId: Long, remoteId: String): AgentMessage? = db.readableDatabase.query(
        M.TABLE, null, "${M.AGENT_ID} = ? AND ${M.REMOTE_ID} = ?", arrayOf(agentId.toString(), remoteId), null, null, null, "1",
    ).use { c -> if (c.moveToFirst()) c.toMessage() else null }

    /** Writes the new text / state / error of message [id]; null leaves a field as is. */
    fun update(id: Long, text: String? = null, state: MessageState? = null, error: String? = null, clearError: Boolean = false) {
        val values = ContentValues().apply {
            if (text != null) put(M.TEXT, text)
            if (state != null) put(M.STATE, state.name)
            if (error != null) put(M.ERROR, error) else if (clearError) putNull(M.ERROR)
        }
        if (values.size() == 0) return
        db.writableDatabase.update(M.TABLE, values, "${M.ID} = ?", arrayOf(id.toString()))
        changed()
    }

    fun deleteMessage(id: Long) {
        db.writableDatabase.delete(M.TABLE, "${M.ID} = ?", arrayOf(id.toString()))
        changed()
    }

    fun decide(agentId: Long, requestId: String, decision: Decision) {
        db.writableDatabase.update(
            M.TABLE,
            ContentValues().apply { put(M.PERM_DECISION, decision.name) },
            "${M.AGENT_ID} = ? AND ${M.PERM_REQUEST} = ?",
            arrayOf(agentId.toString(), requestId),
        )
        changed()
    }

    /** Messages of stateless agents still marked Pending from a run the process didn't finish. */
    fun failInterrupted(reason: String) {
        db.writableDatabase.update(
            M.TABLE,
            ContentValues().apply {
                put(M.STATE, MessageState.Failed.name)
                put(M.ERROR, reason)
            },
            "${M.STATE} = ? AND ${M.ROLE} = ?",
            arrayOf(MessageState.Pending.name, Role.Assistant.name),
        )
        changed()
    }

    // ---- Rows ---------------------------------------------------------------------------------

    private fun draftValues(draft: AgentDraft) = ContentValues().apply {
        put(A.NAME, draft.name.trim())
        put(A.KIND, draft.kind.name)
        put(A.BASE_URL, draft.baseUrl)
        put(A.MODEL, draft.model.trim())
        put(A.SYSTEM_PROMPT, draft.systemPrompt.trim())
    }

    private fun messageValues(
        agentId: Long,
        role: Role,
        text: String,
        state: MessageState,
        session: String,
        remoteId: String?,
        createdAt: Long = clock(),
    ) = ContentValues().apply {
        put(M.AGENT_ID, agentId)
        put(M.ROLE, role.name)
        put(M.TEXT, text)
        put(M.STATE, state.name)
        put(M.CREATED_AT, createdAt)
        put(M.REMOTE_ID, remoteId)
        put(M.SESSION_ID, session)
    }

    private fun Cursor.toAgent() = Agent(
        id = long(A.ID),
        name = string(A.NAME).orEmpty(),
        kind = AgentKind.fromKey(string(A.KIND)),
        baseUrl = string(A.BASE_URL).orEmpty(),
        model = string(A.MODEL).orEmpty(),
        systemPrompt = string(A.SYSTEM_PROMPT).orEmpty(),
        hasToken = !isNull(getColumnIndexOrThrow(A.TOKEN)),
        sessionId = string(A.SESSION_ID).orEmpty(),
        readUpTo = long(A.READ_UP_TO),
        eventCursor = long(A.EVENT_CURSOR),
        muted = long(A.MUTED) != 0L,
        pinned = long(A.PINNED) != 0L,
        createdAt = long(A.CREATED_AT),
    )

    private fun Cursor.toMessage(): AgentMessage {
        val request = string(M.PERM_REQUEST)
        return AgentMessage(
            id = long(M.ID),
            agentId = long(M.AGENT_ID),
            role = Role.entries.firstOrNull { it.name == string(M.ROLE) } ?: Role.Notice,
            text = string(M.TEXT).orEmpty(),
            state = MessageState.entries.firstOrNull { it.name == string(M.STATE) } ?: MessageState.Done,
            createdAt = long(M.CREATED_AT),
            remoteId = string(M.REMOTE_ID),
            error = string(M.ERROR),
            sessionId = string(M.SESSION_ID).orEmpty(),
            permission = request?.let {
                PermissionRequest(
                    requestId = it,
                    toolName = string(M.PERM_TOOL).orEmpty(),
                    description = string(M.PERM_DESCRIPTION).orEmpty(),
                    inputPreview = string(M.PERM_PREVIEW).orEmpty(),
                    decision = Decision.entries.firstOrNull { d -> d.name == string(M.PERM_DECISION) },
                )
            },
        )
    }

    private fun Cursor.long(column: String): Long = getLong(getColumnIndexOrThrow(column))

    private fun Cursor.string(column: String): String? {
        val index = getColumnIndexOrThrow(column)
        return if (isNull(index)) null else getString(index)
    }

    private inline fun SQLiteDatabase.transaction(block: SQLiteDatabase.() -> Unit) {
        beginTransaction()
        try {
            block()
            setTransactionSuccessful()
        } finally {
            endTransaction()
        }
    }

    private fun newSessionId(): String = UUID.randomUUID().toString()

    private object A {
        const val TABLE = "agents"
        const val ID = "_id"
        const val NAME = "name"
        const val KIND = "kind"
        const val BASE_URL = "base_url"
        const val MODEL = "model"
        const val SYSTEM_PROMPT = "system_prompt"
        const val TOKEN = "token"
        const val SESSION_ID = "session_id"
        const val READ_UP_TO = "read_up_to"
        const val EVENT_CURSOR = "event_cursor"
        const val MUTED = "muted"
        const val PINNED = "pinned"
        const val CREATED_AT = "created_at"
    }

    private object M {
        const val TABLE = "agent_messages"
        const val ID = "_id"
        const val AGENT_ID = "agent_id"
        const val ROLE = "role"
        const val TEXT = "text"
        const val STATE = "state"
        const val CREATED_AT = "created_at"
        const val REMOTE_ID = "remote_id"
        const val ERROR = "error"
        const val SESSION_ID = "session_id"
        const val PERM_REQUEST = "perm_request_id"
        const val PERM_TOOL = "perm_tool"
        const val PERM_DESCRIPTION = "perm_description"
        const val PERM_PREVIEW = "perm_preview"
        const val PERM_DECISION = "perm_decision"
    }

    /** Version 1: agents and their messages. */
    private class Helper(context: Context, name: String?) : SQLiteOpenHelper(context, name, null, 1) {
        override fun onConfigure(db: SQLiteDatabase) {
            if (databaseName != null) db.enableWriteAheadLogging()
        }

        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE ${A.TABLE} (
                    ${A.ID} INTEGER PRIMARY KEY AUTOINCREMENT,
                    ${A.NAME} TEXT NOT NULL,
                    ${A.KIND} TEXT NOT NULL,
                    ${A.BASE_URL} TEXT NOT NULL,
                    ${A.MODEL} TEXT NOT NULL DEFAULT '',
                    ${A.SYSTEM_PROMPT} TEXT NOT NULL DEFAULT '',
                    ${A.TOKEN} BLOB,
                    ${A.SESSION_ID} TEXT NOT NULL,
                    ${A.READ_UP_TO} INTEGER NOT NULL DEFAULT 0,
                    ${A.EVENT_CURSOR} INTEGER NOT NULL DEFAULT 0,
                    ${A.MUTED} INTEGER NOT NULL DEFAULT 0,
                    ${A.PINNED} INTEGER NOT NULL DEFAULT 0,
                    ${A.CREATED_AT} INTEGER NOT NULL
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE TABLE ${M.TABLE} (
                    ${M.ID} INTEGER PRIMARY KEY AUTOINCREMENT,
                    ${M.AGENT_ID} INTEGER NOT NULL,
                    ${M.ROLE} TEXT NOT NULL,
                    ${M.TEXT} TEXT NOT NULL,
                    ${M.STATE} TEXT NOT NULL,
                    ${M.CREATED_AT} INTEGER NOT NULL,
                    ${M.REMOTE_ID} TEXT,
                    ${M.ERROR} TEXT,
                    ${M.SESSION_ID} TEXT NOT NULL DEFAULT '',
                    ${M.PERM_REQUEST} TEXT,
                    ${M.PERM_TOOL} TEXT,
                    ${M.PERM_DESCRIPTION} TEXT,
                    ${M.PERM_PREVIEW} TEXT,
                    ${M.PERM_DECISION} TEXT
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX agent_messages_chat ON ${M.TABLE} (${M.AGENT_ID}, ${M.ID})")
            db.execSQL("CREATE INDEX agent_messages_remote ON ${M.TABLE} (${M.AGENT_ID}, ${M.REMOTE_ID})")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }

    companion object {
        const val DB_NAME = "agents.db"
    }
}
