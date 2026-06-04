package com.example.data.models

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "user_profile")
data class UserProfile(
    @PrimaryKey val id: Int = 1,
    val nickname: String = "Kavitsu",
    val birthday: String = "",
    val balance: Double = 0.0,
    val registeredAt: Long = System.currentTimeMillis(),
    val interestedIn: String = "Relationship",
    val place: String = "Delhi",
    val language: String = "Hindi",
    val isVerified18Plus: Boolean = false,
    val profileCreated: Boolean = false
)

@Entity(tableName = "experts")
data class Expert(
    @PrimaryKey val id: String,
    val name: String,
    val age: Int,
    val city: String,
    val state: String,
    val isOnline: Boolean,
    val isBusy: Boolean,
    val category: String, // Star, Relationship, Marriage, Confidence
    val pricePerMin: Double,
    val rating: Double,
    val bio: String,
    val language: String,
    val avatarEmoji: String // Emojis / avatars to make it fully client-side and colorful
)

@Entity(tableName = "call_history")
data class CallRecord(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val expertId: String,
    val expertName: String,
    val avatarEmoji: String,
    val timestamp: Long,
    val durationSeconds: Int,
    val cost: Double,
    val status: String // "Connected", "Missed", "Busy", "Cancelled"
)

@Entity(tableName = "transactions")
data class WalletTransaction(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val amount: Double,
    val extraPercent: Int,
    val type: String, // "Credit" (Added money), "Debit" (Spent on calls)
    val description: String,
    val timestamp: Long = System.currentTimeMillis()
)
