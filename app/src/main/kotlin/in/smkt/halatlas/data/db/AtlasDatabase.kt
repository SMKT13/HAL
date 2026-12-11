package `in`.smkt.halatlas.data.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

@Database(
    entities = [
        TransactionEntity::class, RealisedAdjustmentEntity::class, TradePlanEntity::class,
        JournalEntryEntity::class, AuditEntryEntity::class, CandleEntity::class, QuoteEntity::class,
        AnnouncementEntity::class, ChatMessageEntity::class, OptionChainRowEntity::class, FundamentalEntity::class,
    ],
    version = AtlasDatabase.VERSION,
    exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2)],
)
abstract class AtlasDatabase : RoomDatabase() {
    abstract fun transactions(): TransactionDao
    abstract fun adjustments(): AdjustmentDao
    abstract fun tradePlans(): TradePlanDao
    abstract fun journal(): JournalDao
    abstract fun audit(): AuditDao
    abstract fun market(): MarketDao
    abstract fun announcements(): AnnouncementDao
    abstract fun chat(): ChatDao
    abstract fun derivatives(): DerivativesDao

    companion object {
        const val VERSION = 2
        const val NAME = "halatlas.db"

        /** All migrations, in order. Destructive migration is never enabled: portfolio history must survive upgrades. */
        val MIGRATIONS = arrayOf<androidx.room.migration.Migration>()

        fun open(context: Context, passphrase: ByteArray): AtlasDatabase {
            System.loadLibrary("sqlcipher")
            return Room.databaseBuilder(context, AtlasDatabase::class.java, NAME)
                .openHelperFactory(SupportOpenHelperFactory(passphrase))
                .addMigrations(*MIGRATIONS)
                .build()
        }
    }
}
