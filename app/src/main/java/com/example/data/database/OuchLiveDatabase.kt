package com.example.data.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.data.dao.CallRecordDao
import com.example.data.dao.ExpertDao
import com.example.data.dao.UserProfileDao
import com.example.data.dao.WalletTransactionDao
import com.example.data.models.CallRecord
import com.example.data.models.Expert
import com.example.data.models.UserProfile
import com.example.data.models.WalletTransaction

@Database(
    entities = [UserProfile::class, Expert::class, CallRecord::class, WalletTransaction::class],
    version = 3,
    exportSchema = false
)
abstract class OuchLiveDatabase : RoomDatabase() {
    abstract fun userProfileDao(): UserProfileDao
    abstract fun expertDao(): ExpertDao
    abstract fun callRecordDao(): CallRecordDao
    abstract fun walletTransactionDao(): WalletTransactionDao

    companion object {
        @Volatile
        private var INSTANCE: OuchLiveDatabase? = null

        fun getDatabase(context: Context): OuchLiveDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    OuchLiveDatabase::class.java,
                    "ouchlive_database"
                )
                .fallbackToDestructiveMigration()
                .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
