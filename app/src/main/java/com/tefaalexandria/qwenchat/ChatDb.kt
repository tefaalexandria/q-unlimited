package com.tefaalexandria.qwenchat

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.flow.MutableStateFlow

data class ChatMessage(
    val id: Long,
    val conversationId: Long,
    val role: String, // "user" | "assistant" | "error"
    val text: String,
    val ts: Long
)

data class Conversation(
    val id: Long,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    val archived: Boolean,
    val pinned: Boolean = false
)

/** One message found by the conversation search. */
data class SearchHit(
    val conversationId: Long,
    val conversationTitle: String,
    val text: String,
    val ts: Long
)

/** In-memory mirror of the DB so the UI updates live while the service works. */
object ChatBus {
    /** Messages of the currently open conversation. */
    val messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val conversations = MutableStateFlow<List<Conversation>>(emptyList())
    /** Currently open conversation, or null for a brand-new empty chat. */
    val currentConversationId = MutableStateFlow<Long?>(null)
    /** Epoch millis when the current request started, or 0 when idle. */
    val waitingSince = MutableStateFlow(0L)
    /** Conversation the pending reply belongs to. */
    val waitingConversationId = MutableStateFlow<Long?>(null)
    @Volatile var serviceRunning = false
}

class ChatDb(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "qwenchat.db", null, 3) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE conversations (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "title TEXT NOT NULL DEFAULT '', " +
                "created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, " +
                "archived INTEGER NOT NULL DEFAULT 0, pinned INTEGER NOT NULL DEFAULT 0)"
        )
        db.execSQL(
            "CREATE TABLE messages (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "conversation_id INTEGER NOT NULL DEFAULT 0, " +
                "role TEXT NOT NULL, text TEXT NOT NULL, ts INTEGER NOT NULL)"
        )
        db.execSQL("CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE conversations ADD COLUMN pinned INTEGER NOT NULL DEFAULT 0")
        }
        if (oldVersion < 2) {
            // v1 -> v2: multi-conversation. Existing single history becomes
            // the first conversation so nothing is lost on update.
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS conversations (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "title TEXT NOT NULL DEFAULT '', " +
                    "created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, " +
                    "archived INTEGER NOT NULL DEFAULT 0)"
            )
            db.execSQL(
                "ALTER TABLE messages ADD COLUMN conversation_id INTEGER NOT NULL DEFAULT 0"
            )
            var convId: Long? = null
            db.rawQuery(
                "SELECT COUNT(*), MIN(ts), MAX(ts) FROM messages", null
            ).use { c ->
                if (c.moveToFirst() && c.getLong(0) > 0) {
                    val created = c.getLong(1)
                    val updated = c.getLong(2)
                    var title = "محادثة سابقة"
                    db.rawQuery(
                        "SELECT text FROM messages WHERE role='user' ORDER BY id ASC LIMIT 1",
                        null
                    ).use { t ->
                        if (t.moveToFirst()) title = makeTitle(t.getString(0))
                    }
                    convId = db.insert(
                        "conversations", null,
                        ContentValues().apply {
                            put("title", title)
                            put("created_at", created)
                            put("updated_at", updated)
                            put("archived", 0)
                        }
                    )
                    db.execSQL(
                        "UPDATE messages SET conversation_id=? WHERE conversation_id=0",
                        arrayOf(convId.toString())
                    )
                }
            }
            // Tie any pending reply to the migrated conversation.
            val hasPending = db.rawQuery(
                "SELECT value FROM meta WHERE key='pending_prompt'", null
            ).use { it.moveToFirst() }
            if (hasPending) {
                if (convId == null) {
                    val now = System.currentTimeMillis()
                    convId = db.insert(
                        "conversations", null,
                        ContentValues().apply {
                            put("title", "محادثة جديدة")
                            put("created_at", now); put("updated_at", now)
                            put("archived", 0)
                        }
                    )
                }
                putMeta(db, "pending_conv", convId.toString())
            }
            if (convId != null) putMeta(db, "current_conversation", convId.toString())
        }
    }

    companion object {
        fun makeTitle(firstUserText: String): String {
            val oneLine = firstUserText.trim().replace(Regex("\\s+"), " ")
            return if (oneLine.length <= 40) oneLine else oneLine.take(40).trimEnd() + "…"
        }
    }

    // ---- conversations ----

    fun loadConversations(): List<Conversation> {
        val out = mutableListOf<Conversation>()
        readableDatabase.query(
            "conversations",
            arrayOf("id", "title", "created_at", "updated_at", "archived", "pinned"),
            null, null, null, null, "pinned DESC, updated_at DESC"
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    Conversation(
                        c.getLong(0),
                        c.getString(1).ifBlank { "محادثة جديدة" },
                        c.getLong(2), c.getLong(3), c.getInt(4) != 0, c.getInt(5) != 0
                    )
                )
            }
        }
        return out
    }

    /** One conversation as a JSON document the user can save anywhere. */
    fun exportConversation(id: Long): String {
        val conv = loadConversations().firstOrNull { it.id == id }
        val messages = loadMessages(id)
        val arr = org.json.JSONArray()
        messages.forEach { m ->
            arr.put(
                org.json.JSONObject()
                    .put("role", m.role)
                    .put("text", m.text)
                    .put("ts", m.ts)
            )
        }
        return org.json.JSONObject()
            .put("app", "Q unlimited")
            .put("title", conv?.title ?: "محادثة")
            .put("exported_at", System.currentTimeMillis())
            .put("messages", arr)
            .toString(2)
    }

    /** Every conversation and message, for a full backup. */
    fun exportAll(): String {
        val convs = org.json.JSONArray()
        loadConversations().forEach { conv ->
            val messages = org.json.JSONArray()
            loadMessages(conv.id).forEach { m ->
                messages.put(
                    org.json.JSONObject()
                        .put("role", m.role)
                        .put("text", m.text)
                        .put("ts", m.ts)
                )
            }
            convs.put(
                org.json.JSONObject()
                    .put("title", conv.title)
                    .put("created_at", conv.createdAt)
                    .put("pinned", conv.pinned)
                    .put("archived", conv.archived)
                    .put("messages", messages)
            )
        }
        return org.json.JSONObject()
            .put("app", "Q unlimited")
            .put("exported_at", System.currentTimeMillis())
            .put("conversations", convs)
            .toString(2)
    }

    fun setPinned(id: Long, pinned: Boolean) {
        writableDatabase.update(
            "conversations",
            ContentValues().apply { put("pinned", if (pinned) 1 else 0) },
            "id=?", arrayOf(id.toString())
        )
        refreshConversations()
    }

    /** Every message matching [query], newest first, with its conversation. */
    fun searchMessages(query: String, limit: Int = 60): List<SearchHit> {
        val out = mutableListOf<SearchHit>()
        val like = "%" + query.trim() + "%"
        readableDatabase.rawQuery(
            "SELECT m.id, m.conversation_id, m.role, m.text, m.ts, c.title " +
                "FROM messages m JOIN conversations c ON c.id = m.conversation_id " +
                "WHERE m.text LIKE ? ORDER BY m.ts DESC LIMIT ?",
            arrayOf(like, limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    SearchHit(
                        c.getLong(1), c.getString(5).ifBlank { "محادثة" },
                        c.getString(3), c.getLong(4)
                    )
                )
            }
        }
        return out
    }

    fun refreshConversations() {
        ChatBus.conversations.value = loadConversations()
    }

    fun conversationExists(id: Long): Boolean =
        readableDatabase.query(
            "conversations", arrayOf("id"), "id=?", arrayOf(id.toString()),
            null, null, null
        ).use { it.moveToFirst() }

    fun createConversation(title: String = ""): Long {
        val now = System.currentTimeMillis()
        val id = writableDatabase.insert(
            "conversations", null,
            ContentValues().apply {
                put("title", title)
                put("created_at", now); put("updated_at", now); put("archived", 0)
            }
        )
        refreshConversations()
        return id
    }

    /** Open a conversation in the UI (null = new empty chat). */
    fun openConversation(id: Long?) {
        ChatBus.currentConversationId.value = id
        ChatBus.messages.value = if (id == null) emptyList() else loadMessages(id)
        if (id != null) putMeta(writableDatabase, "current_conversation", id.toString())
        else writableDatabase.delete("meta", "key='current_conversation'", null)
    }

    fun savedCurrentConversationId(): Long? =
        getMeta("current_conversation")?.toLongOrNull()

    fun renameConversation(id: Long, title: String) {
        writableDatabase.update(
            "conversations",
            ContentValues().apply { put("title", title.trim()) },
            "id=?", arrayOf(id.toString())
        )
        refreshConversations()
    }

    fun setArchived(id: Long, archived: Boolean) {
        writableDatabase.update(
            "conversations",
            ContentValues().apply { put("archived", if (archived) 1 else 0) },
            "id=?", arrayOf(id.toString())
        )
        refreshConversations()
    }

    fun deleteConversation(id: Long) {
        val db = writableDatabase
        db.delete("messages", "conversation_id=?", arrayOf(id.toString()))
        db.delete("conversations", "id=?", arrayOf(id.toString()))
        refreshConversations()
        if (ChatBus.currentConversationId.value == id) {
            val next = ChatBus.conversations.value.firstOrNull { !it.archived }
            openConversation(next?.id)
        }
    }

    // ---- messages ----

    /** Text of the newest user message, used when regenerating a reply. */
    fun lastUserText(conversationId: Long): String? =
        readableDatabase.rawQuery(
            "SELECT text FROM messages WHERE conversation_id=? AND role='user' " +
                "ORDER BY id DESC LIMIT 1",
            arrayOf(conversationId.toString())
        ).use { if (it.moveToFirst()) it.getString(0) else null }

    /** Drops the newest assistant reply so it can be regenerated. */
    fun deleteLastAssistant(conversationId: Long) {
        val db = writableDatabase
        val id = db.rawQuery(
            "SELECT id FROM messages WHERE conversation_id=? AND role='assistant' " +
                "ORDER BY id DESC LIMIT 1",
            arrayOf(conversationId.toString())
        ).use { if (it.moveToFirst()) it.getLong(0) else -1L }
        if (id > 0) db.delete("messages", "id=?", arrayOf(id.toString()))
        ChatBus.messages.value = loadMessages(conversationId)
    }

    fun loadMessages(conversationId: Long): List<ChatMessage> {
        val out = mutableListOf<ChatMessage>()
        readableDatabase.query(
            "messages", arrayOf("id", "conversation_id", "role", "text", "ts"),
            "conversation_id=?", arrayOf(conversationId.toString()),
            null, null, "id ASC"
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    ChatMessage(
                        c.getLong(0), c.getLong(1), c.getString(2),
                        c.getString(3), c.getLong(4)
                    )
                )
            }
        }
        return out
    }

    fun addMessage(conversationId: Long, role: String, text: String): ChatMessage {
        val ts = System.currentTimeMillis()
        val db = writableDatabase
        val id = db.insert(
            "messages", null,
            ContentValues().apply {
                put("conversation_id", conversationId)
                put("role", role); put("text", text); put("ts", ts)
            }
        )
        // Touch conversation; auto-title from the first user message.
        val conv = loadConversations().firstOrNull { it.id == conversationId }
        val values = ContentValues().apply { put("updated_at", ts) }
        if (role == "user" && (conv == null || conv.title.isBlank() ||
                conv.title == "محادثة جديدة")
        ) {
            values.put("title", makeTitle(text))
        }
        db.update("conversations", values, "id=?", arrayOf(conversationId.toString()))
        val msg = ChatMessage(id, conversationId, role, text, ts)
        if (ChatBus.currentConversationId.value == conversationId) {
            ChatBus.messages.value = ChatBus.messages.value + msg
        }
        refreshConversations()
        return msg
    }

    // ---- pending request state (survives process death) ----
    fun setPending(prompt: String, startedAt: Long, conversationId: Long) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            putMeta(db, "pending_prompt", prompt)
            putMeta(db, "pending_since", startedAt.toString())
            putMeta(db, "pending_conv", conversationId.toString())
            db.delete("meta", "key IN ('pending_event','pending_partial')", null)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun setPendingEvent(eventId: String) {
        putMeta(writableDatabase, "pending_event", eventId)
    }

    fun setPendingPartial(text: String) {
        putMeta(writableDatabase, "pending_partial", text)
    }

    fun pendingPartial(): String? = getMeta("pending_partial")
    fun pendingPrompt(): String? = getMeta("pending_prompt")
    fun pendingEvent(): String? = getMeta("pending_event")
    fun pendingSince(): Long = getMeta("pending_since")?.toLongOrNull() ?: 0L
    fun pendingConversationId(): Long? = getMeta("pending_conv")?.toLongOrNull()

    fun clearPending() {
        writableDatabase.delete(
            "meta",
            "key IN ('pending_prompt','pending_event','pending_since','pending_conv','pending_partial')",
            null
        )
    }

    private fun putMeta(db: SQLiteDatabase, key: String, value: String) {
        db.insertWithOnConflict(
            "meta", null,
            ContentValues().apply { put("key", key); put("value", value) },
            SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    private fun getMeta(key: String): String? {
        readableDatabase.query(
            "meta", arrayOf("value"), "key=?", arrayOf(key), null, null, null
        ).use { c -> return if (c.moveToFirst()) c.getString(0) else null }
    }
}
