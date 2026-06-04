package com.example.data.dao

import androidx.room.*
import com.example.data.models.CallRecord
import com.example.data.models.Expert
import com.example.data.models.UserProfile
import com.example.data.models.WalletTransaction
import kotlinx.coroutines.flow.Flow

@Dao
interface UserProfileDao {
    @Query("SELECT * FROM user_profile WHERE id = 1 LIMIT 1")
    fun getUserProfile(): Flow<UserProfile?>

    @Query("SELECT * FROM user_profile WHERE id = 1 LIMIT 1")
    suspend fun getUserProfileOneShot(): UserProfile?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdateUserProfile(profile: UserProfile)

    @Query("UPDATE user_profile SET balance = balance + :amount WHERE id = 1")
    suspend fun creditBalance(amount: Double)

    @Query("UPDATE user_profile SET balance = balance - :amount WHERE id = 1")
    suspend fun debitBalance(amount: Double)

    @Query("UPDATE user_profile SET nickname = :nickname, birthday = :birthday, interestedIn = :interestedIn WHERE id = 1")
    suspend fun updateNicknameBirthdayAndInterest(nickname: String, birthday: String, interestedIn: String)
}

@Dao
interface ExpertDao {
    @Query("SELECT * FROM experts")
    fun getAllExperts(): Flow<List<Expert>>

    @Query("SELECT * FROM experts WHERE id = :id LIMIT 1")
    suspend fun getExpertById(id: String): Expert?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertExperts(experts: List<Expert>)

    @Query("DELETE FROM experts")
    suspend fun deleteAllExperts()

    @Query("UPDATE experts SET isOnline = :isOnline, isBusy = :isBusy WHERE id = :id")
    suspend fun updateStatus(id: String, isOnline: Boolean, isBusy: Boolean)
}

@Dao
interface CallRecordDao {
    @Query("SELECT * FROM call_history ORDER BY timestamp DESC")
    fun getAllCalls(): Flow<List<CallRecord>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCallRecord(record: CallRecord)

    @Query("DELETE FROM call_history")
    suspend fun clearHistory()
}

@Dao
interface WalletTransactionDao {
    @Query("SELECT * FROM transactions ORDER BY timestamp DESC")
    fun getAllTransactions(): Flow<List<WalletTransaction>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTransaction(transaction: WalletTransaction)

    @Query("DELETE FROM transactions")
    suspend fun clearTransactions()
}
