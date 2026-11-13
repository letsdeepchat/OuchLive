package com.example.live

import android.content.Context
import com.example.BuildConfig
import com.example.data.AppDatabase
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Shared singletons for the live features. */
class LiveServices private constructor(context: Context) {
    val db: AppDatabase = AppDatabase.get(context)

    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        // Keeps NAT mappings open and detects a dead network quickly on the live socket.
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    val serverUrl: String = BuildConfig.LIVE_SERVER_URL.trim()

    val api = LiveApi(serverUrl, http)

    companion object {
        @Volatile private var instance: LiveServices? = null

        fun get(context: Context): LiveServices = instance ?: synchronized(this) {
            instance ?: LiveServices(context.applicationContext).also { instance = it }
        }
    }
}
