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

@Dao
interface ChatDao {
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
