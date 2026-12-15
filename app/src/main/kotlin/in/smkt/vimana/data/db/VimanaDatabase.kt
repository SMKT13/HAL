package `in`.smkt.vimana.data.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import androidx.room.migration.Migration

@Database(
    entities = [
        TransactionEntity::class, RealisedAdjustmentEntity::class, TradePlanEntity::class,
        JournalEntryEntity::class, AuditEntryEntity::class, CandleEntity::class, QuoteEntity::class,
        AnnouncementEntity::class, ChatMessageEntity::class, OptionChainRowEntity::class, FundamentalEntity::class,
        NotificationEntity::class, SignalEntity::class, SignalTakeEntity::class, PriceAlertEntity::class,
        FeeScheduleEntity::class, DailyMtmEntity::class, AiBriefingEntity::class, PeerRatioEntity::class,
        TradeTagEntity::class,
    ],
    version = VimanaDatabase.VERSION,
    exportSchema = true,
    autoMigrations = [
        AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5), AutoMigration(from = 5, to = 6), AutoMigration(from = 6, to = 7),
        AutoMigration(from = 7, to = 8), AutoMigration(from = 8, to = 9),
        AutoMigration(from = 9, to = 10), AutoMigration(from = 10, to = 11),
        AutoMigration(from = 11, to = 12),
    ],
)
@Suppress("TooManyFunctions") // one accessor per DAO
abstract class VimanaDatabase : RoomDatabase() {
    abstract fun transactions(): TransactionDao
    abstract fun adjustments(): AdjustmentDao
    abstract fun tradePlans(): TradePlanDao
    abstract fun journal(): JournalDao
    abstract fun audit(): AuditDao
    abstract fun market(): MarketDao
    abstract fun announcements(): AnnouncementDao
    abstract fun chat(): ChatDao
    abstract fun derivatives(): DerivativesDao
    abstract fun notifications(): NotificationDao
    abstract fun signals(): SignalDao
    abstract fun signalTakes(): SignalTakeDao
    abstract fun priceAlerts(): PriceAlertDao
    abstract fun feeSchedule(): FeeScheduleDao
    abstract fun dailyMtm(): DailyMtmDao
    abstract fun aiBriefings(): AiBriefingDao
    abstract fun peerRatios(): PeerRatioDao
    abstract fun tradeTags(): TradeTagDao

    companion object {
        const val VERSION = 12
        const val NAME = "vimana.db"

        /** All migrations, in order. Destructive migration is never enabled: portfolio history must survive upgrades. */
        val MIGRATIONS = arrayOf<Migration>()

        fun open(context: Context, passphrase: ByteArray): VimanaDatabase {
            System.loadLibrary("sqlcipher")
            return Room.databaseBuilder(context, VimanaDatabase::class.java, NAME)
                .openHelperFactory(SupportOpenHelperFactory(passphrase))
                .addMigrations(*MIGRATIONS)
                .build()
        }
    }
}
