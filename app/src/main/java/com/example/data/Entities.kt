package com.example.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "user_profile")
data class UserProfile(
    @PrimaryKey val id: Int = 1,
    val nickname: String,
    val birthDate: String,
    val darkMode: Boolean = false,
    val blockScreenshots: Boolean = true,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "messages", indices = [Index("companionId")])
data class ChatMessage(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val companionId: String,
    val role: String,
    val text: String,
    val timestamp: Long = System.currentTimeMillis()
) {
    companion object {
        const val ROLE_USER = "user"
        const val ROLE_MODEL = "model"
    }
}

/** The account on the OuchLive server used for live 1-on-1 sessions. One row (id = 1). */
@Entity(tableName = "live_account")
data class LiveAccount(
    @PrimaryKey val id: Int = 1,
    val userId: String,
    val token: String,
    val identity: String,
    val country: String
)

/** A finished live session, kept on this device only for the Recent Calls screen. */
@Entity(tableName = "call_history", indices = [Index("startedAt")])
data class CallRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: String,
    val mode: String,
    val kind: String,
    val peerNickname: String,
    val peerIdentity: String,
    val peerCountry: String,
    val startedAt: Long,
    val connectedMs: Long,
    val costPaise: Long,
    val endReason: String
)
