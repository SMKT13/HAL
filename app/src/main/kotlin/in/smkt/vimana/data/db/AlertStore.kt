package `in`.smkt.vimana.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow


/**
 * A spot price alert linked to one position leg ([legKey] = the leg's instrument key). Insert-only:
 * an edit voids the old row and inserts a new one. When the leg is closed or changed the alert is
 * flagged ([orphanedAtMillis]) rather than deleted, so the owner sees it no longer matches. Added in DB v7.
 */
@Entity(tableName = "price_alerts", indices = [Index("legKey")])
data class PriceAlertEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val legKey: String,
    val underlying: String,
    /** Instrument whose last price is watched (normally the underlying's spot). */
    val watchKey: String,
    /** ABOVE or BELOW. */
    val direction: String,
    val levelPaise: Long,
    val note: String,
    /** Open quantity of the leg (signed, buy positive) when the alert was set; a later change flags the alert. */
    val legQuantityAtCreate: Int,
    val createdAtMillis: Long,
    val firedAtMillis: Long? = null,
    val orphanedAtMillis: Long? = null,
    val orphanReason: String? = null,
    val voided: Boolean = false,
    val voidReason: String? = null,
    val replacesId: Long? = null,
)

/** An alert shown in Notifications. [dedupeKey] makes each event appear once. */
@Entity(tableName = "notifications", indices = [Index(value = ["dedupeKey"], unique = true)])
data class NotificationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val atMillis: Long,
    /** PLAN_EXIT, PRICE_ALERT, TREND_ALERT, CLOSE_ALERT or NEWS. */
    val kind: String,
    val title: String,
    val body: String,
    val dedupeKey: String,
    val read: Boolean = false,
    val tradePlanId: Long? = null,
)

@Dao
interface PriceAlertDao {
    @Query("SELECT * FROM price_alerts WHERE voided = 0 ORDER BY createdAtMillis, id")
    fun observeActive(): Flow<List<PriceAlertEntity>>

    @Query("SELECT * FROM price_alerts WHERE voided = 0 ORDER BY createdAtMillis, id")
    suspend fun active(): List<PriceAlertEntity>

    @Query("SELECT * FROM price_alerts WHERE id = :id")
    suspend fun byId(id: Long): PriceAlertEntity?

    @Insert
    suspend fun insert(a: PriceAlertEntity): Long

    @Query("UPDATE price_alerts SET voided = 1, voidReason = :reason WHERE id = :id AND voided = 0")
    suspend fun markVoided(id: Long, reason: String): Int

    @Query("UPDATE price_alerts SET firedAtMillis = :at WHERE id = :id AND firedAtMillis IS NULL AND voided = 0")
    suspend fun markFired(id: Long, at: Long): Int

    @Query("UPDATE price_alerts SET orphanedAtMillis = :at, orphanReason = :reason WHERE id = :id AND orphanedAtMillis IS NULL AND voided = 0")
    suspend fun markOrphaned(id: Long, at: Long, reason: String): Int

    @Insert
    suspend fun audit(e: AuditEntryEntity): Long

    /** Creates an alert, or replaces [replacing] (void + insert). Atomic and audited. */
    @Transaction
    suspend fun save(a: PriceAlertEntity, replacing: Long?, now: Long): Long {
        if (replacing != null && markVoided(replacing, "edited") == 1) {
            audit(AuditEntryEntity(atMillis = now, entity = "price_alert", entityId = replacing, action = "VOID", detail = "edited"))
        }
        val id = insert(a.copy(id = 0, createdAtMillis = now, replacesId = replacing, firedAtMillis = null, orphanedAtMillis = null, orphanReason = null))
        audit(AuditEntryEntity(atMillis = now, entity = "price_alert", entityId = id, action = "CREATE",
            detail = "${a.watchKey} ${a.direction} ${a.levelPaise}p for leg ${a.legKey}"))
        return id
    }

    @Transaction
    suspend fun remove(id: Long, now: Long): Boolean {
        val changed = markVoided(id, "removed") == 1
        if (changed) audit(AuditEntryEntity(atMillis = now, entity = "price_alert", entityId = id, action = "VOID", detail = "removed"))
        return changed
    }

    /** Flags an alert whose leg was closed or changed. Audited; the alert stays visible. */
    @Transaction
    suspend fun flagOrphan(id: Long, reason: String, now: Long): Boolean {
        val changed = markOrphaned(id, now, reason) == 1
        if (changed) audit(AuditEntryEntity(atMillis = now, entity = "price_alert", entityId = id, action = "ORPHAN", detail = reason))
        return changed
    }
}

@Dao
interface NotificationDao {
    @Query("SELECT * FROM notifications ORDER BY atMillis DESC, id DESC LIMIT 200")
    fun observeAll(): Flow<List<NotificationEntity>>

    @Query("SELECT COUNT(*) FROM notifications WHERE read = 0")
    fun observeUnread(): Flow<Int>

    /** Returns -1 when an alert with the same key already exists. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(n: NotificationEntity): Long

    @Query("SELECT COUNT(*) FROM notifications WHERE dedupeKey = :key")
    suspend fun countKey(key: String): Int

    @Query("UPDATE notifications SET read = 1 WHERE read = 0")
    suspend fun markAllRead()

    @Query("DELETE FROM notifications WHERE kind = 'NEWS' AND atMillis < :beforeMillis")
    suspend fun deleteNewsBefore(beforeMillis: Long)
}
