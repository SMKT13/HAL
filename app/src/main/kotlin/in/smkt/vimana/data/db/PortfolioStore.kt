package `in`.smkt.vimana.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow


/**
 * Transactions are append-only. A wrong entry is voided (with a reason and an audit record),
 * never edited or deleted, so history can always be reconstructed.
 */
@Entity(
    tableName = "transactions",
    indices = [Index("instrumentKey"), Index("tradeEpochDay"), Index(value = ["source", "externalRef"], unique = true)],
)
data class TransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val instrumentKey: String,
    val underlying: String,
    val instrumentType: String,
    val expiryEpochDay: Long?,
    val strikePaise: Long?,
    val lotSize: Int,
    val side: String,
    val quantity: Int,
    val pricePaise: Long,
    val tradeEpochDay: Long,
    val chargesPaise: Long,
    val kind: String,
    val notes: String,
    val tradePlanId: Long?,
    /** MANUAL, CSV, BROKER or SAMPLE. SAMPLE rows are demo data: never mixed into real totals, removable with "Clear samples". */
    val source: String,
    /** Broker trade id or CSV row hash, used to prevent duplicate imports. Null for manual entries. */
    val externalRef: String?,
    val createdAtMillis: Long,
    val voided: Boolean = false,
    val voidReason: String? = null,
    /** Replay order within a day; null means "use id". A corrected trade inherits the original's. Added in DB v4. */
    val orderKey: Long? = null,
)

@Entity(tableName = "realised_adjustments")
data class RealisedAdjustmentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val epochDay: Long,
    val amountPaise: Long,
    val note: String,
    val createdAtMillis: Long,
    val voided: Boolean = false,
    /** Why the entry was removed; null while active. Added in schema v11. */
    val voidReason: String? = null,
)

/** Original plan values; never modified after creation. */
@Entity(tableName = "trade_plans")
data class TradePlanEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val strategyVersion: String,
    val setup: String,
    val direction: String,
    val instrumentKey: String,
    val entryPaise: Long,
    val stopLossPaise: Long?,
    val target1Paise: Long?,
    val target2Paise: Long?,
    val entryTimeMillis: Long,
    val notes: String,
    val createdAtMillis: Long,
)

@Entity(tableName = "journal_entries", indices = [Index("tradePlanId")])
data class JournalEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val tradePlanId: Long?,
    val atMillis: Long,
    val text: String,
)

/**
 * A journal tag on a closing trade (schema v12). One row per trade and tag. Tags are notes about
 * behaviour: they never change any P&L. Tag names are core TradeTag names.
 */
@Entity(tableName = "trade_tags", indices = [Index(value = ["txnId", "tag"], unique = true)])
data class TradeTagEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val txnId: Long,
    val tag: String,
    val createdAtMillis: Long,
)

@Entity(tableName = "audit_log", indices = [Index("entity", "entityId")])
data class AuditEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val atMillis: Long,
    val entity: String,
    val entityId: Long,
    val action: String,
    val detail: String,
)

/** One snapshot per day of the day's P&L and lifetime net, overwritten by each refresh that day (DB v8). Market-derived, not an edit of any trade. */
@Entity(tableName = "daily_mtm")
data class DailyMtmEntity(
    @PrimaryKey val epochDay: Long,
    val dayPnlPaise: Long,
    val lifetimeNetPaise: Long?,
    val asOfMillis: Long,
)


@Dao
interface TransactionDao {
    @Query("SELECT * FROM transactions WHERE voided = 0 ORDER BY tradeEpochDay, COALESCE(orderKey, id), id")
    fun observeActive(): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions ORDER BY tradeEpochDay, COALESCE(orderKey, id), id")
    suspend fun all(): List<TransactionEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(t: TransactionEntity): Long

    /** Inserts, skipping rows whose (source, externalRef) already exists. Returns new row ids (-1 for skipped). */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnoringDuplicates(t: List<TransactionEntity>): List<Long>

    @Query("UPDATE transactions SET voided = 1, voidReason = :reason WHERE id = :id AND voided = 0")
    suspend fun markVoided(id: Long, reason: String): Int

    @Insert
    suspend fun audit(e: AuditEntryEntity): Long

    @Transaction
    suspend fun insertWithAudit(t: TransactionEntity, now: Long): Long {
        val id = insert(t)
        audit(AuditEntryEntity(atMillis = now, entity = "transaction", entityId = id, action = "CREATE", detail = "${t.side} ${t.quantity} ${t.instrumentKey} @ ${t.pricePaise}p via ${t.source}"))
        return id
    }

    /** Inserts several trades as one unit (e.g. a rollover's close and open); all or none are saved, each audited. */
    @Transaction
    suspend fun insertAllWithAudit(rows: List<TransactionEntity>, now: Long, note: String): List<Long> = rows.map { t ->
        val id = insert(t)
        audit(AuditEntryEntity(atMillis = now, entity = "transaction", entityId = id, action = "CREATE",
            detail = "${t.side} ${t.quantity} ${t.instrumentKey} @ ${t.pricePaise}p via ${t.source} ($note)"))
        id
    }

    /** Imports rows, skipping duplicates, and audits each row actually added. Returns the number added. */
    @Transaction
    suspend fun importWithAudit(rows: List<TransactionEntity>, now: Long): Int {
        val ids = insertIgnoringDuplicates(rows)
        var added = 0
        ids.forEachIndexed { i, id ->
            if (id > 0) {
                added++
                val t = rows[i]
                audit(AuditEntryEntity(atMillis = now, entity = "transaction", entityId = id, action = "IMPORT", detail = "${t.side} ${t.quantity} ${t.instrumentKey} @ ${t.pricePaise}p via ${t.source} ref ${t.externalRef}"))
            }
        }
        return added
    }

    /** Voids every trade in [ids] for the same [reason], each audited; fails if any was already voided. */
    @Transaction
    suspend fun voidAllWithAudit(ids: List<Long>, reason: String, now: Long) =
        ids.forEach { id -> check(voidWithAudit(id, reason, now)) { "Trade $id changed; try again" } }

    @Query("SELECT id FROM transactions WHERE voided = 1 AND voidReason = :reason")
    suspend fun idsVoidedFor(reason: String): List<Long>

    /** Undoing an import only: brings back the trades that import had taken out, each audited. */
    @Query("UPDATE transactions SET voided = 0, voidReason = NULL WHERE id = :id AND voided = 1")
    suspend fun markActive(id: Long): Int

    /** Undoing an import only: marks its references as undone, so the same file can be imported again. */
    @Query("UPDATE transactions SET externalRef = :prefix || externalRef WHERE source = 'CSV' AND createdAtMillis = :importId AND externalRef IS NOT NULL")
    suspend fun releaseImportRefs(importId: Long, prefix: String): Int

    @Query("SELECT id FROM transactions WHERE source = 'SAMPLE' AND voided = 0")
    suspend fun activeSampleIds(): List<Long>

    /** "Clear samples": voids every SAMPLE row (audited, history kept). Never touches MANUAL, CSV or BROKER rows. */
    @Transaction
    suspend fun clearSamples(now: Long): Int {
        val ids = activeSampleIds()
        ids.forEach { id ->
            markVoided(id, CLEAR_SAMPLES_REASON)
            audit(AuditEntryEntity(atMillis = now, entity = "transaction", entityId = id, action = "VOID", detail = CLEAR_SAMPLES_REASON))
        }
        return ids.size
    }

    @Transaction
    suspend fun voidWithAudit(id: Long, reason: String, now: Long): Boolean {
        require(reason.isNotBlank()) { "A reason is required to void a transaction" }
        val changed = markVoided(id, reason) == 1
        if (changed) audit(AuditEntryEntity(atMillis = now, entity = "transaction", entityId = id, action = "VOID", detail = reason))
        return changed
    }

    /**
     * Correcting a trade: the original is voided (kept, with the reason) and the corrected copy
     * inserted, in one database transaction. History stays visible; nothing is overwritten.
     */
    @Transaction
    suspend fun replaceWithAudit(oldId: Long, replacement: TransactionEntity, reason: String, now: Long): Long {
        require(reason.isNotBlank()) { "A reason is required to edit a transaction" }
        val old = checkNotNull(byId(oldId)) { "Transaction $oldId not found" }
        check(old.kind == "TRADE") { "Expiry settlements can't be edited. Void it and settle again." }
        check(markVoided(oldId, "Edited: $reason") == 1) { "Transaction $oldId is already voided" }
        audit(AuditEntryEntity(atMillis = now, entity = "transaction", entityId = oldId, action = "VOID", detail = "Edited: $reason"))
        // Keeps the original's place among same-day trades.
        val id = insert(replacement.copy(orderKey = old.orderKey ?: old.id))
        // Journal tags follow the corrected trade, so editing a price never drops them.
        copyTags(oldId, id)
        audit(AuditEntryEntity(atMillis = now, entity = "transaction", entityId = id, action = "CREATE",
            detail = "Replaces #$oldId: ${replacement.side} ${replacement.quantity} ${replacement.instrumentKey} @ ${replacement.pricePaise}p"))
        return id
    }

    /**
     * Voids exactly [ids] (the current open cycle of one contract, chosen by the caller), each
     * audited with the reason, all or nothing. Fails if any of them changed in the meantime.
     */
    @Transaction
    suspend fun voidTradesWithAudit(ids: List<Long>, reason: String, now: Long): Int {
        require(reason.isNotBlank()) { "A reason is required to remove a position" }
        ids.forEach { id -> check(voidWithAudit(id, "Position removed: $reason", now)) { "Trade $id changed; try again" } }
        return ids.size
    }

    @Query("SELECT * FROM transactions WHERE id = :id")
    suspend fun byId(id: Long): TransactionEntity?

    @Query("INSERT OR IGNORE INTO trade_tags (txnId, tag, createdAtMillis) SELECT :newId, tag, createdAtMillis FROM trade_tags WHERE txnId = :oldId")
    suspend fun copyTags(oldId: Long, newId: Long)

    @Query("SELECT * FROM transactions WHERE instrumentKey = :key AND voided = 0")
    suspend fun activeFor(key: String): List<TransactionEntity>
}


const val CLEAR_SAMPLES_REASON = "Cleared sample data"

@Dao
interface AdjustmentDao {
    @Query("SELECT * FROM realised_adjustments WHERE voided = 0 ORDER BY epochDay, id")
    fun observeActive(): Flow<List<RealisedAdjustmentEntity>>

    @Insert
    suspend fun insert(a: RealisedAdjustmentEntity): Long

    @Query("SELECT * FROM realised_adjustments WHERE voided = 0 ORDER BY epochDay, id")
    suspend fun activeOnce(): List<RealisedAdjustmentEntity>

    @Query("UPDATE realised_adjustments SET voided = 1, voidReason = :reason WHERE id = :id AND voided = 0")
    suspend fun markVoided(id: Long, reason: String): Int

    @Query("SELECT id FROM realised_adjustments WHERE voided = 1 AND voidReason = :reason")
    suspend fun idsVoidedFor(reason: String): List<Long>

    /** Undoing an import only: brings back the figure that import had replaced. */
    @Query("UPDATE realised_adjustments SET voided = 0, voidReason = NULL WHERE id = :id AND voided = 1")
    suspend fun markActive(id: Long): Int

    @Insert
    suspend fun audit(e: AuditEntryEntity): Long

    /** Voids the entry and writes its audit record in one transaction, so neither can happen alone. */
    @Transaction
    suspend fun voidWithAudit(id: Long, reason: String, atMillis: Long): Boolean {
        if (markVoided(id, reason) != 1) return false
        audit(AuditEntryEntity(atMillis = atMillis, entity = "adjustment", entityId = id, action = "VOID", detail = reason))
        return true
    }
}

@Dao
interface TradePlanDao {
    @Query("SELECT * FROM trade_plans ORDER BY entryTimeMillis DESC")
    fun observeAll(): Flow<List<TradePlanEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(p: TradePlanEntity): Long
}

@Dao
interface JournalDao {
    @Query("SELECT * FROM journal_entries WHERE tradePlanId = :planId ORDER BY atMillis")
    fun observeForPlan(planId: Long): Flow<List<JournalEntryEntity>>

    @Query("SELECT * FROM journal_entries ORDER BY atMillis")
    fun observeAll(): Flow<List<JournalEntryEntity>>

    @Insert
    suspend fun insert(e: JournalEntryEntity): Long
}

@Dao
interface TradeTagDao {
    @Query("SELECT * FROM trade_tags ORDER BY txnId, tag")
    fun observeAll(): Flow<List<TradeTagEntity>>

    @Insert(onConflict = androidx.room.OnConflictStrategy.IGNORE)
    suspend fun insert(t: TradeTagEntity): Long

    @Query("DELETE FROM trade_tags WHERE txnId = :txnId AND tag = :tag")
    suspend fun delete(txnId: Long, tag: String): Int

    @Insert
    suspend fun audit(e: AuditEntryEntity): Long

    /** Adds or removes one tag with its audit record, in one transaction. Returns true if anything changed. */
    @Transaction
    suspend fun setWithAudit(txnId: Long, tag: String, on: Boolean, atMillis: Long): Boolean {
        val changed = if (on) insert(TradeTagEntity(txnId = txnId, tag = tag, createdAtMillis = atMillis)) != -1L else delete(txnId, tag) == 1
        if (changed) audit(AuditEntryEntity(atMillis = atMillis, entity = "trade_tag", entityId = txnId,
            action = if (on) "TAG" else "UNTAG", detail = tag))
        return changed
    }
}

@Dao
interface AuditDao {
    @Query("SELECT * FROM audit_log ORDER BY atMillis DESC, id DESC")
    fun observeAll(): Flow<List<AuditEntryEntity>>

    /** Times of the entries of one kind, newest first (each import is recorded under the time it was made). */
    @Query("SELECT entityId FROM audit_log WHERE entity = :entity AND `action` = :action ORDER BY entityId DESC")
    fun observeIds(entity: String, action: String): Flow<List<Long>>
}

@Dao
interface DailyMtmDao {
    @Upsert
    suspend fun upsert(row: DailyMtmEntity)

    @Query("SELECT * FROM daily_mtm WHERE epochDay >= :fromDay ORDER BY epochDay")
    fun observeSince(fromDay: Long): Flow<List<DailyMtmEntity>>
}
