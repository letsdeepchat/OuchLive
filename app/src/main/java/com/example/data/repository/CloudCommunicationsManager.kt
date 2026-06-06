package com.example.data.repository

import android.util.Log
import com.example.security.SecureBidirectionalCrypto
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class OnlineSearcher(
    val deviceId: String,
    val nickname: String,
    val matchType: String,
    val gender: String,
    val timestamp: Long
)

data class OuchSessionInvitation(
    val sessionId: String,
    val senderId: String,
    val senderName: String,
    val mode: String
)

data class OuchNetworkMessage(
    val senderId: String,
    val senderName: String,
    val text: String,
    val timestamp: Long
)

object CloudCommunicationsManager {
    private const val TAG = "CloudCommsManager"
    private const val BASE_URL = "https://kvdb.io/f4gWhb3pYhNq3oPL8M2Y9B/"

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .build()

    private val mediaType = "application/json".toMediaType()

    /**
     * Post a string value to a specific KVDB endpoint
     */
    private fun writeValue(key: String, valueString: String): Boolean {
        val url = "$BASE_URL$key"
        val body = valueString.toRequestBody(mediaType)
        val request = Request.Builder().url(url).post(body).build()
        try {
            client.newCall(request).execute().use { response ->
                return response.isSuccessful
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error writing key $key: ${e.message}", e)
        }
        return false
    }

    /**
     * Read a string value from a specific KVDB endpoint
     */
    private fun readValue(key: String): String? {
        val url = "$BASE_URL$key"
        val request = Request.Builder().url(url).get().build()
        try {
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val res = response.body?.string()
                    if (res != null && res.trim().isNotEmpty() && res.trim() != "null") {
                        return res
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error reading key $key: ${e.message}")
        }
        return null
    }

    /**
     * Delete/Clear a key
     */
    fun deleteKey(key: String): Boolean {
        val url = "$BASE_URL$key"
        val request = Request.Builder().url(url).delete().build()
        try {
            client.newCall(request).execute().use { response ->
                return response.isSuccessful
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error deleting key $key: ${e.message}")
        }
        return false
    }

    /**
     * Fetches current pool, cleans old ones (older than 25 seconds), finds matching,
     * and either pairs them up OR registers themselves to wait for invitations.
     */
     fun matchmakeOrEnlist(
        myId: String,
        myName: String,
        matchType: String,
        gender: String
     ): OuchSessionInvitation? {
        val poolKey = "ouch_matching_pool"
        val rawPool = readValue(poolKey)
        val now = System.currentTimeMillis()
        
        val activeList = mutableListOf<OnlineSearcher>()
        if (rawPool != null) {
            try {
                val arr = JSONArray(rawPool)
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val ageMs = now - obj.optLong("timestamp", 0)
                    // Keep search requests within active 20 seconds window
                    if (ageMs < 20000) {
                        activeList.add(
                            OnlineSearcher(
                                deviceId = obj.getString("deviceId"),
                                nickname = obj.getString("nickname"),
                                matchType = obj.getString("matchType"),
                                gender = obj.getString("gender"),
                                timestamp = obj.getLong("timestamp")
                            )
                        )
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error parsing matching pool: ${e.message}")
            }
        }

        // Always register/enlist myself with a fresh timestamp to keep my presence alive
        activeList.removeAll { it.deviceId == myId }
        activeList.add(OnlineSearcher(myId, myName, matchType, gender, now))

        // Try to find an overlap searching user (exclude myself)
        val match = activeList.firstOrNull { it.deviceId != myId && it.matchType == matchType }

        if (match != null) {
            // Set up a symmetric shared session connection key
            val firstId = if (myId < match.deviceId) myId else match.deviceId
            val secondId = if (myId < match.deviceId) match.deviceId else myId
            val sessId = "session_${firstId}_${secondId}"

            val invite = OuchSessionInvitation(
                sessionId = sessId,
                senderId = myId,
                senderName = myName,
                mode = matchType
            )

            // DUAL-INITIATION ELECTOR (DETERMINISTIC):
            // The user with the lexicographically smaller device ID is designated the Initiator.
            // The Initiator clears the candidates from the pool and registers the invitation.
            if (myId < match.deviceId) {
                activeList.removeAll { it.deviceId == myId || it.deviceId == match.deviceId }
                writePoolBack(activeList)

                // Write invitation record to receiver's private alert mailbox
                val inviteJson = JSONObject().apply {
                    put("sessionId", sessId)
                    put("senderId", myId)
                    put("senderName", myName)
                    put("mode", matchType)
                }
                writeValue("ouch_invite_${match.deviceId}", inviteJson.toString())
                Log.d(TAG, "DETERMINISTIC PAIRING: $myId initiating stream session $sessId with receiver ${match.deviceId}")
                return invite
            } else {
                // We are the designated Receiver! We write the pool back (including our registration)
                // and wait for the designated Initiator to send the invitation.
                writePoolBack(activeList)
                Log.d(TAG, "DETERMINISTIC PAIRING: $myId is receiver for match ${match.deviceId}, enlisting and waiting for invite on $sessId")
                return null
            }
        } else {
            // NO ACTIVE MATCH FOUND YET: register/enlist myself in the pool
            writePoolBack(activeList)
            Log.d(TAG, "No candidate match, enlisted self: $myName in matching pool.")
            return null
        }
    }

    private fun writePoolBack(list: List<OnlineSearcher>) {
        val arr = JSONArray()
        list.forEach { item ->
            val obj = JSONObject().apply {
                put("deviceId", item.deviceId)
                put("nickname", item.nickname)
                put("matchType", item.matchType)
                put("gender", item.gender)
                put("timestamp", item.timestamp)
            }
            arr.put(obj)
        }
        writeValue("ouch_matching_pool", arr.toString())
    }

    /**
     * Poll incoming invitations for the user's device id
     */
    fun checkForInvitations(deviceId: String): OuchSessionInvitation? {
        val rawInvite = readValue("ouch_invite_$deviceId") ?: return null
        try {
            val json = JSONObject(rawInvite)
            return OuchSessionInvitation(
                sessionId = json.getString("sessionId"),
                senderId = json.getString("senderId"),
                senderName = json.getString("senderName"),
                mode = json.getString("mode")
            )
        } catch (e: Exception) {
            Log.e(TAG, "Error reading invite: ${e.message}")
        }
        return null
    }

    /**
     * Send chat text to a shared session's live history array
     */
    fun sendChatMessage(sessionId: String, senderId: String, senderName: String, text: String) {
        val key = "ouch_chat_$sessionId"
        val rawMsgs = readValue(key)
        val arr = if (rawMsgs != null) {
            try { JSONArray(rawMsgs) } catch (e: Exception) { JSONArray() }
        } else {
            JSONArray()
        }

        val encryptedText = SecureBidirectionalCrypto.encrypt(text, sessionId)

        val obj = JSONObject().apply {
            put("senderId", senderId)
            put("senderName", senderName)
            put("text", encryptedText)
            put("timestamp", System.currentTimeMillis())
        }
        arr.put(obj)
        
        writeValue(key, arr.toString())
        Log.d(TAG, "Message published on stream: $sessionId - $text (encrypted: $encryptedText)")
    }

    /**
     * Fetch all history objects for a live sync session
     */
    fun fetchChatMessages(sessionId: String): List<OuchNetworkMessage> {
        val key = "ouch_chat_$sessionId"
        val rawMsgs = readValue(key) ?: return emptyList()
        val list = mutableListOf<OuchNetworkMessage>()
        try {
            val arr = JSONArray(rawMsgs)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val encryptedText = obj.getString("text")
                val decryptedText = SecureBidirectionalCrypto.decrypt(encryptedText, sessionId)
                list.add(
                    OuchNetworkMessage(
                        senderId = obj.getString("senderId"),
                        senderName = obj.getString("senderName"),
                        text = decryptedText,
                        timestamp = obj.getLong("timestamp")
                    )
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching stream messages for $sessionId: ${e.message}")
        }
        return list
    }
}
