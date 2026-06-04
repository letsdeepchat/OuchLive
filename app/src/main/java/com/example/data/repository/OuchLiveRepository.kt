package com.example.data.repository

import com.example.data.dao.CallRecordDao
import com.example.data.dao.ExpertDao
import com.example.data.dao.UserProfileDao
import com.example.data.dao.WalletTransactionDao
import com.example.data.models.CallRecord
import com.example.data.models.Expert
import com.example.data.models.UserProfile
import com.example.data.models.WalletTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

class OuchLiveRepository(
    private val userDao: UserProfileDao,
    private val expertDao: ExpertDao,
    private val callDao: CallRecordDao,
    private val txDao: WalletTransactionDao
) {
    val userProfile: Flow<UserProfile?> = userDao.getUserProfile()
    val allExperts: Flow<List<Expert>> = expertDao.getAllExperts()
    val callHistory: Flow<List<CallRecord>> = callDao.getAllCalls()
    val transactionHistory: Flow<List<WalletTransaction>> = txDao.getAllTransactions()

    suspend fun getOrCreateProfile(deviceId: String): UserProfile {
        val existing = userDao.getUserProfileOneShot()
        if (existing == null) {
            // Check if there is active backup on the cloud for this specific device
            val remote = CloudWalletSyncManager.fetchRemoteBackup(deviceId)
            if (remote != null) {
                userDao.insertOrUpdateUserProfile(remote)
                return remote
            } else {
                val defaultProfile = UserProfile(id = 1, nickname = "Kavitsu", birthday = "01/01/2000", balance = 0.0)
                userDao.insertOrUpdateUserProfile(defaultProfile)
                return defaultProfile
            }
        }
        return existing
    }

    suspend fun syncProfileWithCloud(deviceId: String) {
        val local = userDao.getUserProfileOneShot() ?: return
        val remote = CloudWalletSyncManager.fetchRemoteBackup(deviceId)
        if (remote != null) {
            // Dual sync logic:
            // 1. If cache cleared (local uninitialized/profile empty, but remote is built), pull remote.
            // 2. If remote has higher balance than local (e.g. cache lost but user paid), restore remote balance.
            if (!local.profileCreated && remote.profileCreated) {
                userDao.insertOrUpdateUserProfile(remote)
            } else if (local.balance == 0.0 && remote.balance > 0.0) {
                userDao.insertOrUpdateUserProfile(local.copy(
                    nickname = remote.nickname,
                    birthday = remote.birthday,
                    balance = remote.balance,
                    interestedIn = remote.interestedIn,
                    place = remote.place,
                    language = remote.language,
                    isVerified18Plus = remote.isVerified18Plus,
                    profileCreated = remote.profileCreated
                ))
            } else {
                // Otherwise update the remote store with latest local progress (e.g. active profile usage)
                CloudWalletSyncManager.pushRemoteBackup(deviceId, local)
            }
        } else {
            // First time sync, populate remote backup
            CloudWalletSyncManager.pushRemoteBackup(deviceId, local)
        }
    }

    suspend fun updateNicknameBirthdayAndInterest(nickname: String, birthday: String, interestedIn: String, deviceId: String) {
        userDao.updateNicknameBirthdayAndInterest(nickname, birthday, interestedIn)
        val profile = userDao.getUserProfileOneShot()
        if (profile != null) {
            CloudWalletSyncManager.pushRemoteBackup(deviceId, profile)
        }
    }

    suspend fun updateProfile(profile: UserProfile, deviceId: String) {
        userDao.insertOrUpdateUserProfile(profile)
        CloudWalletSyncManager.pushRemoteBackup(deviceId, profile)
    }

    suspend fun rechargeWallet(amount: Double, extraPercent: Int, deviceId: String) {
        val totalCredit = amount + (amount * (extraPercent / 100.0))
        userDao.creditBalance(totalCredit)

        // Generate a fresh randomized Caller profile alias upon wallet recharge for 100% trace-free sessions
        val randomNum = (1000..9999).random()
        val anonNicknames = listOf("Guest", "Spark", "OuchUser", "SecretTalker", "Nova", "Cosmo", "Zephyr", "Anon", "Xylo")
        val randomName = "${anonNicknames.random()}_$randomNum"

        val existing = userDao.getUserProfileOneShot()
        var updatedProfile: UserProfile? = null
        if (existing != null) {
            updatedProfile = existing.copy(
                nickname = randomName,
                interestedIn = "All",
                profileCreated = true
            )
            userDao.insertOrUpdateUserProfile(updatedProfile)
        }

        txDao.insertTransaction(
            WalletTransaction(
                amount = totalCredit,
                extraPercent = extraPercent,
                type = "Credit",
                description = "Recharged ₹$amount. Randomized Caller Alias: $randomName"
            )
        )

        // Broadcast/Upload updated wallet balance securely to persistent backend associated with Device ID
        val finalProfile = updatedProfile ?: userDao.getUserProfileOneShot()
        if (finalProfile != null) {
            CloudWalletSyncManager.pushRemoteBackup(deviceId, finalProfile)
        }
    }

    suspend fun spendOnCall(amount: Double, description: String, deviceId: String) {
        userDao.debitBalance(amount)
        txDao.insertTransaction(
            WalletTransaction(
                amount = amount,
                extraPercent = 0,
                type = "Debit",
                description = description
            )
        )
        val profile = userDao.getUserProfileOneShot()
        if (profile != null) {
            CloudWalletSyncManager.pushRemoteBackup(deviceId, profile)
        }
    }

    suspend fun logGPayBooking(amount: Double, description: String) {
        txDao.insertTransaction(
            WalletTransaction(
                amount = amount,
                extraPercent = 0,
                type = "Debit",
                description = description
            )
        )
    }

    suspend fun logCall(record: CallRecord) {
        callDao.insertCallRecord(record)
    }

    suspend fun clearHistory() {
        callDao.clearHistory()
    }

    suspend fun populateDefaultExpertsIfNeeded() {
        val current = allExperts.first()
        if (current.isEmpty() || current.none { it.category == "Fantasy talk" }) {
            expertDao.deleteAllExperts()
            val defaults = listOf(
                Expert(
                    id = "expert_manya",
                    name = "Manya Soni",
                    age = 35,
                    city = "Kanpur",
                    state = "UP",
                    isOnline = true,
                    isBusy = false,
                    category = "Marriage",
                    pricePerMin = 1.4,
                    rating = 4.9,
                    bio = "Purani Hindi movies aur sachhi baatein 🎬 - let's talk about wedding planning, relationships, and life!",
                    language = "Hindi",
                    avatarEmoji = "👩"
                ),
                Expert(
                    id = "expert_aru",
                    name = "Aru ✨",
                    age = 22,
                    city = "Delhi",
                    state = "DL",
                    isOnline = true,
                    isBusy = false,
                    category = "Fantasy talk",
                    pricePerMin = 1.6,
                    rating = 4.8,
                    bio = "Safe space to discover your wildest imaginations, secret fantasies, and play talk with zero judgment. 💋 Let's connect!",
                    language = "Hindi & English",
                    avatarEmoji = "🙋‍♀️"
                ),
                Expert(
                    id = "expert_aadhya",
                    name = "Aadhya ❤️",
                    age = 19,
                    city = "Jaipur",
                    state = "RJ",
                    isOnline = true,
                    isBusy = true,
                    category = "Relationship",
                    pricePerMin = 1.4,
                    rating = 4.7,
                    bio = "Dil ki baatein ❤️ - share your heart's secrets, love issues, and romantic longings with me anytime.",
                    language = "Hindi",
                    avatarEmoji = "💃"
                ),
                Expert(
                    id = "expert_shalu",
                    name = "Shalu 🌸",
                    age = 25,
                    city = "Pune",
                    state = "MH",
                    isOnline = true,
                    isBusy = false,
                    category = "Relationship",
                    pricePerMin = 1.4,
                    rating = 4.6,
                    bio = "Sweet talks and relationship advice to soothe your mind. Unburden your heart and speak freely. 🌸",
                    language = "Hindi",
                    avatarEmoji = "🌸"
                ),
                Expert(
                    id = "expert_kavya",
                    name = "Kavya Sweetie",
                    age = 24,
                    city = "Mumbai",
                    state = "MH",
                    isOnline = true,
                    isBusy = false,
                    category = "Threesome",
                    pricePerMin = 1.8,
                    rating = 4.9,
                    bio = "Curious about exploring threesomes or open relationships? Let's chat about fantasy boundaries and desires! 💕",
                    language = "English & Hindi",
                    avatarEmoji = "✨"
                ),
                Expert(
                    id = "expert_priya",
                    name = "Priya Hotty",
                    age = 23,
                    city = "Bangalore",
                    state = "KA",
                    isOnline = true,
                    isBusy = false,
                    category = "Gangbang",
                    pricePerMin = 2.0,
                    rating = 4.9,
                    bio = "Explaining intense group fantasies, dynamic structures, dominance, submission, and safe roll play! 🔥 Fully encrypted call.",
                    language = "English",
                    avatarEmoji = "🔥"
                ),
                Expert(
                    id = "expert_reena",
                    name = "Reena Play",
                    age = 21,
                    city = "Kolkata",
                    state = "WB",
                    isOnline = true,
                    isBusy = true,
                    category = "Fantasy talk",
                    pricePerMin = 1.5,
                    rating = 4.7,
                    bio = "Naughty talks, role play scenarios, and exploring your deepest thoughts on a secure line. Let's make it exciting! 😉",
                    language = "Hindi & Bengali",
                    avatarEmoji = "👩‍🎤"
                ),
                Expert(
                    id = "expert_rahul",
                    name = "Rahul Astro",
                    age = 29,
                    city = "Mumbai",
                    state = "MH",
                    isOnline = true,
                    isBusy = false,
                    category = "Marriage",
                    pricePerMin = 1.5,
                    rating = 4.7,
                    bio = "Kundali matches, wedding planning guidance, compatibility issues, and marital bonding.",
                    language = "Hindi",
                    avatarEmoji = "🤵"
                )
            )
            expertDao.insertExperts(defaults)
        }
    }

    suspend fun getExpertById(id: String): Expert? {
        return expertDao.getExpertById(id)
    }
}
