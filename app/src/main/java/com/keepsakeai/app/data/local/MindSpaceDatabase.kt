package com.keepsakeai.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** 6 → 7: transaction type on expenses and the review queue, plus the credits table. Keeps all existing data. */
val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE expenses ADD COLUMN type TEXT NOT NULL DEFAULT 'EXPENSE'")
        db.execSQL("ALTER TABLE pending_upi_transactions ADD COLUMN type TEXT NOT NULL DEFAULT 'EXPENSE'")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS observed_credits (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "amount REAL NOT NULL, utrRef TEXT, account TEXT, receivedAt INTEGER NOT NULL)"
        )
    }
}

/** 7 → 8: places visited. */
val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS place_visits (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "lat REAL NOT NULL, lng REAL NOT NULL, arrivedAt INTEGER NOT NULL, lastSeenAt INTEGER NOT NULL, " +
                "name TEXT, confirmed INTEGER NOT NULL DEFAULT 0)"
        )
    }
}

/** 8 → 9: where a memory was kept, for "near here" recall. */
val MIGRATION_8_9 = object : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE memories ADD COLUMN lat REAL")
        db.execSQL("ALTER TABLE memories ADD COLUMN lng REAL")
    }
}

/** 9 → 10: places visited was removed, so its table (and the stays in it) is dropped. */
val MIGRATION_9_10 = object : Migration(9, 10) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("DROP TABLE IF EXISTS place_visits")
    }
}

/**
 * Cards in the big in-memory lists are loaded without their search vector (see MEMORY_LIGHT_COLUMNS), so saving one
 * of them writes a blank vector. This trigger puts the stored vector back in that case, so no edit path can lose it.
 * Nothing in trove clears a vector on purpose. A trigger isn't part of Room's schema check, so no version bump.
 */
object KeepVectorTrigger : RoomDatabase.Callback() {
    const val SQL = "CREATE TRIGGER IF NOT EXISTS memories_keep_vector AFTER UPDATE OF embeddingCsv ON memories " +
        "WHEN NEW.embeddingCsv = '' AND OLD.embeddingCsv != '' " +
        "BEGIN UPDATE memories SET embeddingCsv = OLD.embeddingCsv WHERE id = NEW.id; END"

    override fun onOpen(db: SupportSQLiteDatabase) {
        db.execSQL(SQL)
    }
}

class Converters {
    @TypeConverter
    fun fromSource(value: CaptureSource): String = value.name

    @TypeConverter
    fun toSource(value: String): CaptureSource =
        runCatching { CaptureSource.valueOf(value) }.getOrDefault(CaptureSource.TEXT_NOTE)
}

/** 10 → 11: the intents engine's tables. SQL copied from Room's exported schema (app/schemas/…/11.json). */
val MIGRATION_10_11 = object : Migration(10, 11) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `intents` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `dedupeKey` TEXT NOT NULL, `kind` TEXT NOT NULL, `subject` TEXT NOT NULL, `memoryId` INTEGER, `person` TEXT, `place` TEXT, `lat` REAL, `lng` REAL, `dueAt` INTEGER, `amount` REAL, `status` TEXT NOT NULL, `snoozeUntil` INTEGER, `source` TEXT NOT NULL, `paramsJson` TEXT NOT NULL, `suggestion` TEXT, `evidence` TEXT, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `closedAt` INTEGER, `lastNudgedAt` INTEGER)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_intents_dedupeKey` ON `intents` (`dedupeKey`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_intents_status` ON `intents` (`status`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_intents_memoryId` ON `intents` (`memoryId`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `intent_events` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `intentId` INTEGER NOT NULL, `type` TEXT NOT NULL, `note` TEXT NOT NULL, `at` INTEGER NOT NULL)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_intent_events_intentId` ON `intent_events` (`intentId`)")
    }
}

@Database(
    entities = [
        MemoryEntity::class,
        ExpenseEntity::class,
        PendingUpiTransactionEntity::class,
        DigestSuggestionEntity::class,
        AiCallAuditEntity::class,
        PersonalFactEntity::class,
        ObservedCreditEntity::class,
        IntentEntity::class,
        IntentEventEntity::class,
    ],
    version = 11,
    exportSchema = true
)
@TypeConverters(Converters::class)
abstract class MindSpaceDatabase : RoomDatabase() {
    abstract fun dao(): MindSpaceDao

    companion object {
        @Volatile
        private var INSTANCE: MindSpaceDatabase? = null

        fun getInstance(context: Context): MindSpaceDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    MindSpaceDatabase::class.java,
                    "keepsake_ai.db"
                )
                    .addMigrations(MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11)
                    // Never wipe your data on upgrade: a missing or wrong step should fail loudly (the crash reporter
                    // shows it) rather than delete every memory. Only very old versions with no upgrade path are reset.
                    .fallbackToDestructiveMigrationFrom(1, 2, 3, 4, 5)
                    .fallbackToDestructiveMigrationOnDowngrade()
                    .addCallback(KeepVectorTrigger)
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
