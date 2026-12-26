package `in`.smkt.vimana.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "chat_messages", indices = [Index("conversationId")])
data class ChatMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val conversationId: Long,
    /** USER or ASSISTANT. */
    val role: String,
    val text: String,
    /** STANDARD or DEEP_RESEARCH. */
    val mode: String,
    /** Which provider produced the answer: LOCAL or GEMINI. */
    val provider: String,
    /** True if private portfolio data was sent to an external provider for this message. */
    val sharedPortfolio: Boolean,
    val atMillis: Long,
)

/** One earlier chat: its first question and when it was asked. */
data class PastChat(val id: Long, val question: String, val startedAt: Long)

@Dao
interface ChatDao {
    /** The latest 30 chats, newest first, each with its first question. */
    @Query("SELECT conversationId AS id, text AS question, atMillis AS startedAt FROM chat_messages " +
        "WHERE id IN (SELECT MIN(id) FROM chat_messages WHERE role = 'USER' GROUP BY conversationId) ORDER BY conversationId DESC LIMIT 30")
    fun observePastChats(): Flow<List<PastChat>>

    @Query("SELECT * FROM chat_messages WHERE conversationId = :conversationId ORDER BY atMillis, id")
    fun observeConversation(conversationId: Long): Flow<List<ChatMessageEntity>>

    @Query("SELECT DISTINCT conversationId FROM chat_messages ORDER BY conversationId DESC")
    fun observeConversationIds(): Flow<List<Long>>

    @Insert
    suspend fun insert(m: ChatMessageEntity): Long

    @Query("DELETE FROM chat_messages WHERE conversationId = :conversationId")
    suspend fun deleteConversation(conversationId: Long)

    @Query("DELETE FROM chat_messages")
    suspend fun deleteAll()
}
