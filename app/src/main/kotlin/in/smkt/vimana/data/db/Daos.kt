package `in`.smkt.vimana.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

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

    @Query("SELECT * FROM transactions WHERE instrumentKey = :key AND voided = 0")
    suspend fun activeFor(key: String): List<TransactionEntity>
}

@Dao
interface AdjustmentDao {
    @Query("SELECT * FROM realised_adjustments WHERE voided = 0 ORDER BY epochDay, id")
    fun observeActive(): Flow<List<RealisedAdjustmentEntity>>

    @Insert
    suspend fun insert(a: RealisedAdjustmentEntity): Long

    @Query("SELECT * FROM realised_adjustments WHERE voided = 0 ORDER BY epochDay, id")
    suspend fun activeOnce(): List<RealisedAdjustmentEntity>

    @Query("UPDATE realised_adjustments SET voided = 1 WHERE id = :id AND voided = 0")
    suspend fun markVoided(id: Long): Int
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
interface AuditDao {
    @Query("SELECT * FROM audit_log ORDER BY atMillis DESC, id DESC")
    fun observeAll(): Flow<List<AuditEntryEntity>>
}

@Dao
interface MarketDao {
    @Query("SELECT * FROM quotes")
    fun observeQuotes(): Flow<List<QuoteEntity>>

    @Upsert
    suspend fun upsertQuotes(q: List<QuoteEntity>)

    @Query("SELECT * FROM candles WHERE instrumentKey = :key AND interval = :interval ORDER BY timeMillis")
    fun observeCandles(key: String, interval: String): Flow<List<CandleEntity>>

    @Upsert
    suspend fun upsertCandles(c: List<CandleEntity>)

    @Query("SELECT * FROM candles WHERE interval = :interval ORDER BY instrumentKey, timeMillis")
    fun observeAllCandles(interval: String): Flow<List<CandleEntity>>

    @Query("SELECT * FROM candles WHERE instrumentKey = :key AND interval = :interval ORDER BY timeMillis")
    suspend fun candles(key: String, interval: String): List<CandleEntity>

    @Query("SELECT * FROM candles WHERE instrumentKey IN (:keys) AND interval = '1d' AND timeMillis >= :sinceMillis ORDER BY timeMillis")
    fun observeDaily(keys: List<String>, sinceMillis: Long): Flow<List<CandleEntity>>

    @Query("SELECT COUNT(*) FROM candles WHERE instrumentKey = :key AND interval = :interval AND timeMillis BETWEEN :from AND :to")
    suspend fun countCandles(key: String, interval: String, from: Long, to: Long): Int

    @Query("SELECT instrumentKey FROM quotes")
    suspend fun allQuoteKeys(): List<String>

    /** Contract lot size from the latest stored option-chain snapshot, or null if none is stored. */
    @Query("SELECT lotSize FROM option_chain WHERE underlying = :underlying ORDER BY asOfMillis DESC LIMIT 1")
    suspend fun latestLotSize(underlying: String): Int?

    @Query("SELECT lotSize FROM option_chain WHERE underlying = :underlying ORDER BY asOfMillis DESC LIMIT 1")
    fun observeLotSize(underlying: String): Flow<Int?>
}

@Dao
interface AnnouncementDao {
    @Query("SELECT * FROM announcements ORDER BY priority, publishedAtMillis DESC LIMIT :limit")
    fun observeTop(limit: Int): Flow<List<AnnouncementEntity>>

    @Query("SELECT * FROM announcements WHERE saved = 1 ORDER BY publishedAtMillis DESC")
    fun observeSaved(): Flow<List<AnnouncementEntity>>

    /** New items only: an existing id keeps its saved flag. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertNew(a: List<AnnouncementEntity>)

    @Query("UPDATE announcements SET saved = :saved WHERE id = :id")
    suspend fun setSaved(id: String, saved: Boolean)
}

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

@Dao
interface DerivativesDao {
    /** Strikes of the latest stored chain snapshot for one expiry. */
    @Query(
        "SELECT strikePaise FROM option_chain WHERE underlying = :underlying AND expiryEpochDay = :expiry AND asOfMillis = " +
            "(SELECT MAX(asOfMillis) FROM option_chain WHERE underlying = :underlying AND expiryEpochDay = :expiry) ORDER BY strikePaise",
    )
    suspend fun latestStrikes(underlying: String, expiry: Long): List<Long>

    @Query("SELECT * FROM option_chain WHERE underlying = :underlying AND expiryEpochDay = :expiry AND asOfMillis >= :since ORDER BY asOfMillis")
    fun observeChainsSince(underlying: String, expiry: Long, since: Long): Flow<List<OptionChainRowEntity>>

    /** Rows of the most recent snapshot for the nearest stored expiry on or after [todayEpochDay]. */
    @Query("""
        SELECT * FROM option_chain WHERE underlying = :underlying
          AND expiryEpochDay = (SELECT MIN(expiryEpochDay) FROM option_chain WHERE underlying = :underlying AND expiryEpochDay >= :todayEpochDay)
          AND asOfMillis = (SELECT MAX(asOfMillis) FROM option_chain WHERE underlying = :underlying
                AND expiryEpochDay = (SELECT MIN(expiryEpochDay) FROM option_chain WHERE underlying = :underlying AND expiryEpochDay >= :todayEpochDay))
        ORDER BY strikePaise""")
    fun observeLatestChain(underlying: String, todayEpochDay: Long): Flow<List<OptionChainRowEntity>>

    /** The latest snapshot of every expiry on or after [todayEpochDay]. */
    @Query("""
        SELECT * FROM option_chain c WHERE c.underlying = :underlying AND c.expiryEpochDay >= :todayEpochDay
          AND c.asOfMillis = (SELECT MAX(c2.asOfMillis) FROM option_chain c2 WHERE c2.underlying = c.underlying AND c2.expiryEpochDay = c.expiryEpochDay)
        ORDER BY c.expiryEpochDay, c.strikePaise""")
    fun observeLatestChains(underlying: String, todayEpochDay: Long): Flow<List<OptionChainRowEntity>>

    /** Expiries on or after [todayEpochDay] that have a stored chain, nearest first. */
    @Query("SELECT DISTINCT expiryEpochDay FROM option_chain WHERE underlying = :underlying AND expiryEpochDay >= :todayEpochDay ORDER BY expiryEpochDay")
    fun observeChainExpiries(underlying: String, todayEpochDay: Long): Flow<List<Long>>

    /** Rows of the most recent snapshot for one expiry. */
    @Query("""
        SELECT * FROM option_chain WHERE underlying = :underlying AND expiryEpochDay = :expiry
          AND asOfMillis = (SELECT MAX(asOfMillis) FROM option_chain WHERE underlying = :underlying AND expiryEpochDay = :expiry)
        ORDER BY strikePaise""")
    fun observeLatestChainFor(underlying: String, expiry: Long): Flow<List<OptionChainRowEntity>>

    @Upsert
    suspend fun upsertChain(rows: List<OptionChainRowEntity>)

    @Query("DELETE FROM option_chain WHERE asOfMillis < :beforeMillis")
    suspend fun deleteChainsBefore(beforeMillis: Long)

    @Query("SELECT * FROM fundamentals ORDER BY metric, period DESC")
    fun observeFundamentals(): Flow<List<FundamentalEntity>>

    @Upsert
    suspend fun upsertFundamentals(f: List<FundamentalEntity>)
}

@Dao
interface NotificationDao {
    @Query("SELECT * FROM notifications ORDER BY atMillis DESC, id DESC LIMIT 200")
    fun observeAll(): Flow<List<NotificationEntity>>

    @Query("SELECT COUNT(*) FROM notifications WHERE read = 0")
    fun observeUnread(): Flow<Int>

    /** Returns -1 when an alert with the same key already exists. */
    @Insert(onConflict = androidx.room.OnConflictStrategy.IGNORE)
    suspend fun insert(n: NotificationEntity): Long

    @Query("SELECT COUNT(*) FROM notifications WHERE dedupeKey = :key")
    suspend fun countKey(key: String): Int

    @Query("UPDATE notifications SET read = 1 WHERE read = 0")
    suspend fun markAllRead()

    @Query("DELETE FROM notifications WHERE kind = 'NEWS' AND atMillis < :beforeMillis")
    suspend fun deleteNewsBefore(beforeMillis: Long)
}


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


const val CLEAR_SAMPLES_REASON = "Cleared sample data"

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

@Dao
interface DailyMtmDao {
    @Upsert
    suspend fun upsert(row: DailyMtmEntity)

    @Query("SELECT * FROM daily_mtm WHERE epochDay >= :fromDay ORDER BY epochDay")
    fun observeSince(fromDay: Long): Flow<List<DailyMtmEntity>>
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
interface PeerRatioDao {
    @Upsert
    suspend fun upsert(rows: List<PeerRatioEntity>)

    @Query("SELECT * FROM peer_ratios")
    fun observeAll(): Flow<List<PeerRatioEntity>>
}
