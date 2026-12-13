package `in`.smkt.vimana.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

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

@Entity(tableName = "audit_log", indices = [Index("entity", "entityId")])
data class AuditEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val atMillis: Long,
    val entity: String,
    val entityId: Long,
    val action: String,
    val detail: String,
)

@Entity(tableName = "candles", primaryKeys = ["instrumentKey", "interval", "timeMillis"])
data class CandleEntity(
    val instrumentKey: String,
    val interval: String,
    val timeMillis: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volume: Long,
    val openInterest: Long?,
    val source: String,
    val fetchedAtMillis: Long,
)

@Entity(tableName = "quotes")
data class QuoteEntity(
    @PrimaryKey val instrumentKey: String,
    val lastPaise: Long,
    val previousClosePaise: Long?,
    val volume: Long?,
    val openInterest: Long?,
    val previousOpenInterest: Long?,
    val source: String,
    val asOfMillis: Long,
)

@Entity(tableName = "announcements")
data class AnnouncementEntity(
    /** Stable hash of source + normalised title, so the same item from two feeds is stored once. */
    @PrimaryKey val id: String,
    val title: String,
    val summary: String?,
    val source: String,
    /** 1 = official HAL, 2 = NSE/BSE, 3 = government/defence, 4 = financial news. */
    val priority: Int,
    val url: String?,
    val publishedAtMillis: Long,
    val saved: Boolean,
    val fetchedAtMillis: Long,
)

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

/** One strike of a stored option-chain snapshot. A snapshot is identified by (underlying, expiry, asOfMillis). */
@Entity(tableName = "option_chain", primaryKeys = ["underlying", "expiryEpochDay", "asOfMillis", "strikePaise"])
data class OptionChainRowEntity(
    val underlying: String,
    val expiryEpochDay: Long,
    val asOfMillis: Long,
    val strikePaise: Long,
    val underlyingPaise: Long,
    val lotSize: Int,
    val callLtpPaise: Long?, val callOi: Long?, val callOiChange: Long?, val callVolume: Long?, val callIv: Double?,
    val putLtpPaise: Long?, val putOi: Long?, val putOiChange: Long?, val putVolume: Long?, val putIv: Double?,
    val source: String,
)

/** A reported fundamental value with its reporting period and source, e.g. ROE for FY2026. */
@Entity(tableName = "fundamentals", primaryKeys = ["metric", "period"])
data class FundamentalEntity(
    val metric: String,
    val period: String,
    val value: Double,
    val unit: String,
    val source: String,
    val asOfMillis: Long,
)

/** An alert shown in Notifications. [dedupeKey] makes each event appear once. */
@Entity(tableName = "notifications", indices = [Index(value = ["dedupeKey"], unique = true)])
data class NotificationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val atMillis: Long,
    /** PLAN_EXIT or NEWS. */
    val kind: String,
    val title: String,
    val body: String,
    val dedupeKey: String,
    val read: Boolean = false,
    val tradePlanId: Long? = null,
)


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

/** One snapshot per day of the day's P&L and lifetime net, overwritten by each refresh that day (DB v8). Market-derived, not an edit of any trade. */
@Entity(tableName = "daily_mtm")
data class DailyMtmEntity(
    @PrimaryKey val epochDay: Long,
    val dayPnlPaise: Long,
    val lifetimeNetPaise: Long?,
    val asOfMillis: Long,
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

/** Key ratios of a defence peer (P/E, ROE) from Upstox fundamentals (DB v10). Market data, not part of backup. */
@Entity(tableName = "peer_ratios", primaryKeys = ["symbol", "metric"])
data class PeerRatioEntity(
    val symbol: String,
    val metric: String,
    val value: Double,
    val source: String,
    val asOfMillis: Long,
)
