package `in`.smkt.vimana.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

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

/** Key ratios of a defence peer (P/E, ROE) from Upstox fundamentals (DB v10). Market data, not part of backup. */
@Entity(tableName = "peer_ratios", primaryKeys = ["symbol", "metric"])
data class PeerRatioEntity(
    val symbol: String,
    val metric: String,
    val value: Double,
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
    @Query("SELECT lotSize FROM option_chain WHERE underlying = :underlying ORDER BY asOfMillis DESC, expiryEpochDay LIMIT 1")
    suspend fun latestLotSize(underlying: String): Int?

    @Query("SELECT lotSize FROM option_chain WHERE underlying = :underlying ORDER BY asOfMillis DESC, expiryEpochDay LIMIT 1")
    fun observeLotSize(underlying: String): Flow<Int?>
}

@Dao
interface DerivativesDao {
    /** Lot size of one expiry from its latest stored chain, or null if that expiry's chain is not stored. */
    @Query("SELECT lotSize FROM option_chain WHERE underlying = :underlying AND expiryEpochDay = :expiryEpochDay ORDER BY asOfMillis DESC LIMIT 1")
    suspend fun lotSizeFor(underlying: String, expiryEpochDay: Long): Int?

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
interface PeerRatioDao {
    @Upsert
    suspend fun upsert(rows: List<PeerRatioEntity>)

    @Query("SELECT * FROM peer_ratios")
    fun observeAll(): Flow<List<PeerRatioEntity>>
}
