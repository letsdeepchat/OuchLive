package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [UserProfile::class, LiveAccount::class, CallRecord::class],
    version = 4,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun profileDao(): ProfileDao
    abstract fun liveAccountDao(): LiveAccountDao
    abstract fun callRecordDao(): CallRecordDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "ouchlive.db"
            ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4).build().also { instance = it }
        }

        /** Adds the live account and Recent Calls tables. Profiles are kept. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `live_account` (`id` INTEGER NOT NULL, `userId` TEXT NOT NULL, " +
                        "`token` TEXT NOT NULL, `identity` TEXT NOT NULL, `country` TEXT NOT NULL, PRIMARY KEY(`id`))"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `call_history` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`sessionId` TEXT NOT NULL, `mode` TEXT NOT NULL, `kind` TEXT NOT NULL, `peerNickname` TEXT NOT NULL, " +
                        "`peerIdentity` TEXT NOT NULL, `peerCountry` TEXT NOT NULL, `startedAt` INTEGER NOT NULL, " +
                        "`connectedMs` INTEGER NOT NULL, `costPaise` INTEGER NOT NULL, `endReason` TEXT NOT NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_call_history_startedAt` ON `call_history` (`startedAt`)")
            }
        }

        /** Removes the old AI companion conversations. Profile, live account and Recent Calls are kept. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS `messages`")
            }
        }

        /** Recent Calls remember who the partner was (their server id). Existing rows are kept with "". */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `call_history` ADD COLUMN `peerId` TEXT NOT NULL DEFAULT ''")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_call_history_peerId` ON `call_history` (`peerId`)")
            }
        }
    }
}
