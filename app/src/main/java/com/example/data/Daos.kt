package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface ProfileDao {
    @Query("SELECT * FROM user_profile WHERE id = 1 LIMIT 1")
    fun observe(): Flow<UserProfile?>

    @Query("SELECT * FROM user_profile WHERE id = 1 LIMIT 1")
    suspend fun get(): UserProfile?

    @Upsert
    suspend fun upsert(profile: UserProfile)

    @Query("DELETE FROM user_profile")
    suspend fun clear()
}

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages WHERE companionId = :companionId ORDER BY timestamp ASC, id ASC")
    fun observe(companionId: String): Flow<List<ChatMessage>>

    @Query("SELECT * FROM messages WHERE id IN (SELECT MAX(id) FROM messages GROUP BY companionId)")
    fun observeLatest(): Flow<List<ChatMessage>>

    @Query("SELECT * FROM messages WHERE companionId = :companionId ORDER BY timestamp DESC, id DESC LIMIT :limit")
    suspend fun recent(companionId: String, limit: Int): List<ChatMessage>

    @Insert
    suspend fun insert(message: ChatMessage): Long

    @Query("DELETE FROM messages WHERE companionId = :companionId")
    suspend fun clear(companionId: String)

    @Query("DELETE FROM messages")
    suspend fun clearAll()
}

@Dao
interface LiveAccountDao {
    @Query("SELECT * FROM live_account WHERE id = 1 LIMIT 1")
    fun observe(): Flow<LiveAccount?>

    @Query("SELECT * FROM live_account WHERE id = 1 LIMIT 1")
    suspend fun get(): LiveAccount?

    @Upsert
    suspend fun upsert(account: LiveAccount)

    @Query("DELETE FROM live_account")
    suspend fun clear()
}

@Dao
interface CallRecordDao {
    @Query("SELECT * FROM call_history ORDER BY startedAt DESC LIMIT 200")
    fun observeRecent(): Flow<List<CallRecord>>

    @Insert
    suspend fun insert(record: CallRecord): Long

    @Query("DELETE FROM call_history")
    suspend fun clear()
}
