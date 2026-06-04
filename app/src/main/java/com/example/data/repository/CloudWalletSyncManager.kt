package com.example.data.repository

import android.util.Log
import com.example.data.models.UserProfile
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

object CloudWalletSyncManager {
    private const val TAG = "CloudWalletSyncManager"
    
    // Partitions remote store with a dedicated bucket specifically for OuchLive primary users
    private const val BUCKET_URL = "https://kvdb.io/f4gWhb3pYhNq3oPL8M2Y9B/ouch_balance_"

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    /**
     * Retrieve remote backup profile if it exists for this device.
     */
    fun fetchRemoteBackup(deviceId: String): UserProfile? {
        if (deviceId.isEmpty() || deviceId == "fallback_dev_id") return null
        val url = "$BUCKET_URL$deviceId"
        Log.d(TAG, "Fetching backup from remote storage: $url")
        val request = Request.Builder().url(url).get().build()
        
        try {
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val bodyString = response.body?.string() ?: return null
                    if (bodyString.trim().isEmpty() || bodyString.trim() == "null") return null
                    
                    val json = JSONObject(bodyString)
                    return UserProfile(
                        id = 1,
                        nickname = json.optString("nickname", "Guest"),
                        birthday = json.optString("birthday", ""),
                        balance = json.optDouble("balance", 0.0),
                        registeredAt = json.optLong("registeredAt", System.currentTimeMillis()),
                        interestedIn = json.optString("interestedIn", "Relationship"),
                        place = json.optString("place", "Delhi"),
                        language = json.optString("language", "Hindi"),
                        isVerified18Plus = json.optBoolean("isVerified18Plus", false),
                        profileCreated = json.optBoolean("profileCreated", false)
                    )
                } else {
                    Log.w(TAG, "No remote record found or returned negative (Code: ${response.code})")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error executing remote wallet fetch: ${e.message}", e)
        }
        return null
    }

    /**
     * Store the user state to cloud using the Device ID as key
     */
    fun pushRemoteBackup(deviceId: String, profile: UserProfile): Boolean {
        if (deviceId.isEmpty() || deviceId == "fallback_dev_id") return false
        val url = "$BUCKET_URL$deviceId"
        Log.d(TAG, "Pushing state backup to remote storage: $url")
        
        val json = JSONObject().apply {
            put("nickname", profile.nickname)
            put("birthday", profile.birthday)
            put("balance", profile.balance)
            put("registeredAt", profile.registeredAt)
            put("interestedIn", profile.interestedIn)
            put("place", profile.place)
            put("language", profile.language)
            put("isVerified18Plus", profile.isVerified18Plus)
            put("profileCreated", profile.profileCreated)
            put("lastSynced", System.currentTimeMillis())
        }
        
        val mediaType = "application/json".toMediaType()
        val requestBody = json.toString().toRequestBody(mediaType)
        val request = Request.Builder().url(url).post(requestBody).build()
        
        try {
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    Log.d(TAG, "Upload backup accepted for device: $deviceId")
                    return true
                } else {
                    Log.e(TAG, "Backup upload request rejected: ${response.code}")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error executing remote wallet backup upload: ${e.message}", e)
        }
        return false
    }
}
