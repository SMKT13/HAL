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
 * Signal ledger (v3). Append-only: rows are inserted once; while a signal is waiting or live only its
 * progress columns change, and once [lockedAtMillis] is set the row is never updated again.
 */
@Entity(
    tableName = "signals",
    indices = [androidx.room.Index(value = ["underlying", "source", "tradeEpochDay", "instrumentType"], unique = true)],
)
data class SignalEntity(
    @androidx.room.PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ruleVersion: String,
    val source: String,
    val validity: String,
    val underlying: String,
    val instrumentType: String,
    val expiryEpochDay: Long?,
    val strikePaise: Long?,
    val lotSize: Int,
    val side: String,
    val entryLowPaise: Long,
    val entryHighPaise: Long,
    val stopPaise: Long,
    val target1Paise: Long,
    val target2Paise: Long,
    val issuedAtMillis: Long,
    val tradeEpochDay: Long,
    val regime: String?,
    val reason: String,
    /** For a bought option: the view of the future's levels (LONG for CE, SHORT for PE). Null for futures. */
    val levelSide: String? = null,
    val status: String = "WAITING",
    val entryTimeMillis: Long? = null,
    val entryPaise: Long? = null,
    val exitTimeMillis: Long? = null,
    val exitPaise: Long? = null,
    val exitReason: String? = null,
    val grossPaise: Long? = null,
    val netPaise: Long? = null,
    val costPaise: Long? = null,
    val r: Double? = null,
    val completeness: Double? = null,
    val note: String? = null,
    val lockedAtMillis: Long? = null,
    // Added in DB v7 (Trade Tracker audit). Null on rows scored before v7; locked rows are never back-filled.
    /** First bar time at which price passed T1 (one tick through). */
    val t1HitAtMillis: Long? = null,
    /** Most favourable / most adverse price move after entry, in paise per unit (positive = in favour). */
    val mfePaise: Long? = null,
    val maePaise: Long? = null,
    /** Statutory charges + brokerage for one lot round trip, and slippage, both in paise. costPaise = fees + slippage. */
    val feesPaise: Long? = null,
    val slippagePaise: Long? = null,
)


/**
 * What the owner actually did on a signal ("Took it"). Insert-only: an edit voids the old row and
 * inserts a new one that points back to it ([replacesId]); both steps are audited.
 */
@Entity(tableName = "signal_takes", indices = [androidx.room.Index("signalId")])
data class SignalTakeEntity(
    @androidx.room.PrimaryKey(autoGenerate = true) val id: Long = 0,
    val signalId: Long,
    val entryTimeMillis: Long,
    val entryPaise: Long,
    val quantity: Int,
    val exitTimeMillis: Long?,
    val exitPaise: Long?,
    val chargesPaise: Long,
    val createdAtMillis: Long,
    val voided: Boolean = false,
    val replacesId: Long? = null,
)

/** A validated AI briefing (DB v9). [json] is the checked briefing re-encoded by the app, never the raw reply. */
@Entity(tableName = "ai_briefings", indices = [androidx.room.Index(value = ["epochDay"])])
data class AiBriefingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val epochDay: Long,
    val kind: String,
    val createdAtMillis: Long,
    val model: String,
    val json: String,
    val sharedPortfolio: Boolean,
    val focus: String?,
    /** Tracker rows created from this briefing's plans with "Send to Trade Tracker". */
    val futuresSignalId: Long? = null,
    val optionSignalId: Long? = null,
)

/**
 * Dated F&O charge rates. Rates are parts per billion of turnover (1% = 10,000,000). The row with the
 * latest [effectiveFromEpochDay] on or before a trade day applies, so old results keep the rates of
 * their day. Insert-only; added in DB v7.
 */
@Entity(tableName = "fee_schedule", indices = [Index(value = ["segment", "effectiveFromEpochDay"], unique = true)])
data class FeeScheduleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** FUT or OPT. */
    val segment: String,
    val effectiveFromEpochDay: Long,
    val brokeragePerOrderPaise: Long,
    val sttSellPpb: Long,
    val exchangePpb: Long,
    val sebiPpb: Long,
    val stampBuyPpb: Long,
    val ipftPpb: Long,
    val gstPpb: Long,
    /** Where the numbers came from, shown on tap. */
    val sourceNote: String,
    val createdAtMillis: Long,
)


@Dao
interface SignalDao {
    @Query("SELECT * FROM signals ORDER BY issuedAtMillis DESC, id DESC")
    fun observeAll(): Flow<List<SignalEntity>>

    @Query("SELECT * FROM signals ORDER BY issuedAtMillis, id")
    suspend fun all(): List<SignalEntity>

    @Insert(onConflict = androidx.room.OnConflictStrategy.IGNORE)
    suspend fun insert(s: SignalEntity): Long

    /** Progress of a signal that is not final yet. Does nothing once the row is locked. */
    @Query("UPDATE signals SET status = :status, entryTimeMillis = :entryTime, entryPaise = :entry WHERE id = :id AND lockedAtMillis IS NULL")
    suspend fun progress(id: Long, status: String, entryTime: Long?, entry: Long?): Int

    /** Audit details (v7): T1 time, excursions and the split of costs. Only while the row is unlocked; set before [lock]. */
    @Query(
        "UPDATE signals SET t1HitAtMillis = :t1, mfePaise = :mfe, maePaise = :mae, feesPaise = :fees, slippagePaise = :slippage " +
            "WHERE id = :id AND lockedAtMillis IS NULL",
    )
    suspend fun details(id: Long, t1: Long?, mfe: Long?, mae: Long?, fees: Long?, slippage: Long?): Int

    /** Locks the final result. Only the first lock succeeds; a locked result can never be re-scored. */
    @Query(
        "UPDATE signals SET status = :status, entryTimeMillis = :entryTime, entryPaise = :entry, exitTimeMillis = :exitTime, " +
            "exitPaise = :exit, exitReason = :reason, grossPaise = :gross, netPaise = :net, costPaise = :cost, r = :r, " +
            "completeness = :completeness, note = :note, lockedAtMillis = :now WHERE id = :id AND lockedAtMillis IS NULL",
    )
    suspend fun lock(
        id: Long, status: String, entryTime: Long?, entry: Long?, exitTime: Long?, exit: Long?, reason: String?,
        gross: Long?, net: Long?, cost: Long?, r: Double?, completeness: Double?, note: String?, now: Long,
    ): Int
}


@Dao
interface SignalTakeDao {
    @Query("SELECT * FROM signal_takes WHERE voided = 0 ORDER BY signalId, id")
    fun observeActive(): Flow<List<SignalTakeEntity>>

    @Query("SELECT * FROM signal_takes WHERE voided = 0 AND signalId = :signalId")
    suspend fun active(signalId: Long): List<SignalTakeEntity>

    @Insert
    suspend fun insert(t: SignalTakeEntity): Long

    @Query("UPDATE signal_takes SET voided = 1 WHERE id = :id AND voided = 0")
    suspend fun voidTake(id: Long): Int

    @Insert
    suspend fun audit(a: AuditEntryEntity): Long

    /** Records a take, voiding the signal's current take first if there is one. Atomic and audited. */
    @androidx.room.Transaction
    suspend fun record(t: SignalTakeEntity, now: Long): Long {
        val old = active(t.signalId)
        old.forEach { voidTake(it.id); audit(AuditEntryEntity(atMillis = now, entity = "signal_take", entityId = it.id, action = "VOID", detail = "replaced")) }
        val id = insert(t.copy(replacesId = old.lastOrNull()?.id, createdAtMillis = now))
        audit(AuditEntryEntity(atMillis = now, entity = "signal_take", entityId = id, action = "CREATE",
            detail = "signal ${t.signalId}: entry ${t.entryPaise} × ${t.quantity}, exit ${t.exitPaise ?: "open"}, charges ${t.chargesPaise}"))
        return id
    }

    /** Removes the signal's take (voids it; history stays). */
    @androidx.room.Transaction
    suspend fun remove(signalId: Long, now: Long) {
        active(signalId).forEach {
            voidTake(it.id)
            audit(AuditEntryEntity(atMillis = now, entity = "signal_take", entityId = it.id, action = "VOID", detail = "removed"))
        }
    }
}

@Dao
interface AiBriefingDao {
    @Insert
    suspend fun insert(row: AiBriefingEntity): Long

    @Query("SELECT * FROM ai_briefings ORDER BY createdAtMillis DESC, id DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<AiBriefingEntity>>

    @Query("UPDATE ai_briefings SET futuresSignalId = :signalId WHERE id = :id AND futuresSignalId IS NULL")
    suspend fun markFuturesSent(id: Long, signalId: Long)

    @Query("UPDATE ai_briefings SET optionSignalId = :signalId WHERE id = :id AND optionSignalId IS NULL")
    suspend fun markOptionSent(id: Long, signalId: Long)
}

@Dao
interface FeeScheduleDao {
    @Query("SELECT * FROM fee_schedule ORDER BY segment, effectiveFromEpochDay")
    suspend fun all(): List<FeeScheduleEntity>

    @Query("SELECT * FROM fee_schedule ORDER BY segment, effectiveFromEpochDay")
    fun observeAll(): Flow<List<FeeScheduleEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnoringDuplicates(rows: List<FeeScheduleEntity>): List<Long>

    @Insert
    suspend fun audit(e: AuditEntryEntity): Long

    /** Adds rates that start on a new date (existing dates are kept as they are). Audited. */
    @Transaction
    suspend fun addWithAudit(rows: List<FeeScheduleEntity>, now: Long): Int {
        val ids = insertIgnoringDuplicates(rows.map { it.copy(id = 0, createdAtMillis = now) })
        var added = 0
        ids.forEachIndexed { i, id ->
            if (id > 0) {
                added++
                val r = rows[i]
                audit(AuditEntryEntity(atMillis = now, entity = "fee_schedule", entityId = id, action = "CREATE",
                    detail = "${r.segment} from day ${r.effectiveFromEpochDay}: ${r.sourceNote}"))
            }
        }
        return added
    }
}
