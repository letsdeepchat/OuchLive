package com.example.ui.viewmodel

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.data.database.OuchLiveDatabase
import com.example.data.models.CallRecord
import com.example.data.models.Expert
import com.example.data.models.UserProfile
import com.example.data.models.WalletTransaction
import com.example.data.repository.OuchLiveRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.TimeUnit

class OuchLiveViewModel(application: Application) : AndroidViewModel(application) {

    private val repository: OuchLiveRepository

    // Base flows from database
    val userProfile: StateFlow<UserProfile?>
    val allExperts: StateFlow<List<Expert>>
    val callHistory: StateFlow<List<CallRecord>>
    val transactionHistory: StateFlow<List<WalletTransaction>>

    // Selected category filter (All, Star, Relationship, Marriage, Confidence)
    private val _selectedCategory = MutableStateFlow("All")
    val selectedCategory: StateFlow<String> = _selectedCategory.asStateFlow()

    // Filtered lists of expert profiles
    val filteredExperts: StateFlow<List<Expert>>

    // Active Call Simulation States
    private val _currentCallState = MutableStateFlow<CallState>(CallState.Idle)
    val currentCallState: StateFlow<CallState> = _currentCallState.asStateFlow()

    private val _currentCallMode = MutableStateFlow("call")
    val currentCallMode: StateFlow<String> = _currentCallMode.asStateFlow()

    private val _currentCallIsRandom = MutableStateFlow(false)
    val currentCallIsRandom: StateFlow<Boolean> = _currentCallIsRandom.asStateFlow()

    private val _callDurationSeconds = MutableStateFlow(0)
    val callDurationSeconds: StateFlow<Int> = _callDurationSeconds.asStateFlow()

    // Response from expert during simulated AI call
    private val _expertResponseText = MutableStateFlow("Click an option below or type to start talking...")
    val expertResponseText: StateFlow<String> = _expertResponseText.asStateFlow()

    private val _isGeneratingResponse = MutableStateFlow(false)
    val isGeneratingResponse: StateFlow<Boolean> = _isGeneratingResponse.asStateFlow()

    // Dark Mode settings
    private val _isDarkMode = MutableStateFlow(false)
    val isDarkMode: StateFlow<Boolean> = _isDarkMode.asStateFlow()

    private var callTimerJob: Job? = null
    private val okHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    val deviceId: String by lazy {
        android.provider.Settings.Secure.getString(
            getApplication<Application>().contentResolver,
            android.provider.Settings.Secure.ANDROID_ID
        ) ?: "fallback_dev_id"
    }

    init {
        val database = OuchLiveDatabase.getDatabase(application)
        repository = OuchLiveRepository(
            database.userProfileDao(),
            database.expertDao(),
            database.callRecordDao(),
            database.walletTransactionDao()
        )

        // Read or initialize database profile and sample experts
        viewModelScope.launch(Dispatchers.IO) {
            val devId = deviceId
            repository.getOrCreateProfile(devId)
            repository.syncProfileWithCloud(devId)
            repository.populateDefaultExpertsIfNeeded()
        }

        userProfile = repository.userProfile.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = null
        )

        allExperts = repository.allExperts.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

        callHistory = repository.callHistory.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

        transactionHistory = repository.transactionHistory.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

        // Create filtered list of experts based on category
        filteredExperts = combine(allExperts, _selectedCategory) { experts, category ->
            if (category == "All") {
                experts
            } else if (category == "Star") {
                // Return high rated experts or tagged stars
                experts.filter { it.rating >= 4.7 || it.category == "Star" }
            } else {
                experts.filter { it.category.equals(category, ignoreCase = true) }
            }
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )
    }

    // Toggle selected category filter
    fun selectCategory(category: String) {
        _selectedCategory.value = category
    }

    // Toggle Dark Mode
    fun toggleDarkMode() {
        _isDarkMode.value = !_isDarkMode.value
    }

    // Recharge Wallet with a balance pack
    fun rechargeWallet(amount: Double, extraPercent: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.rechargeWallet(amount, extraPercent, deviceId)
        }
    }

    // Secure Google Pay Booking gateway simulation
    fun bookConsultantGPay(expertId: String, packageName: String, amount: Double) {
        viewModelScope.launch(Dispatchers.IO) {
            val expert = repository.getExpertById(expertId) ?: return@launch
            val desc = "GPay Booking: $packageName with ${expert.name} ❇️"
            repository.logGPayBooking(amount, desc)
        }
    }

    // Update custom profile nickname, birthday & interested in category
    fun updateProfile(nickname: String, birthday: String, interestedIn: String) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.updateNicknameBirthdayAndInterest(nickname, birthday, interestedIn, deviceId)
        }
    }

    // Save full user profile object directly
    fun saveUserProfileFull(profile: UserProfile) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.updateProfile(profile, deviceId)
        }
    }

    // Simulating call mechanics
    sealed class CallState {
        object Idle : CallState()
        data class Connecting(val expert: Expert) : CallState()
        data class Active(val expert: Expert, val startTime: Long) : CallState()
        data class Ended(val expert: Expert, val durationSeconds: Int, val totalCost: Double, val reason: String) : CallState()
        data class InsufficientBalance(val expert: Expert) : CallState()
    }

    fun initiateCall(expertId: String, mode: String = "call", isRandom: Boolean = false) {
        _currentCallMode.value = mode
        _currentCallIsRandom.value = isRandom
        viewModelScope.launch(Dispatchers.IO) {
            val expert = repository.getExpertById(expertId) ?: return@launch
            _currentCallState.value = CallState.Connecting(expert)
            _callDurationSeconds.value = 0
            
            val greeting = if (mode == "chat") {
                "Hey! I'm ${expert.name}. Glad we matched for a private message chat here! Tell me, what's on your mind? 💬"
            } else {
                "Hey! It's so nice to connect with you. How can I help you today? ❤️"
            }
            _expertResponseText.value = greeting

            // Wait 2.5 seconds for a realistic ring connection
            delay(2500)

            // Start Session
            startActiveCall(expert)
        }
    }

    private fun startActiveCall(expert: Expert) {
        val startTime = System.currentTimeMillis()
        _currentCallState.value = CallState.Active(expert, startTime)

        // Cancel previous timer
        callTimerJob?.cancel()

        callTimerJob = viewModelScope.launch(Dispatchers.IO) {
            var seconds = 0
            var hourlyBlocksCharged = 0
            val mode = _currentCallMode.value
            val isRandom = _currentCallIsRandom.value

            while (true) {
                delay(1000)
                seconds++
                _callDurationSeconds.value = seconds

                val totalCalls = callHistory.value.size
                val isFree = (mode == "chat" && isRandom) || (totalCalls < 5) || (seconds <= 300)

                if (!isFree) {
                    val chargeableSeconds = seconds - 300
                    val neededBlocks = ((chargeableSeconds - 1) / 3600) + 1
                    
                    if (neededBlocks > hourlyBlocksCharged) {
                        val profile = userProfile.value
                        val chargeRate = 49.0
                        val textLabel = if (mode == "chat") "Chat" else "Call"
                        if (profile == null || profile.balance < chargeRate) {
                            endCall("Free preview limit (5 sessions/5 mins) exceeded. Balance too low.")
                            break
                        } else {
                            val actionWord = if (mode == "chat") "chat" else "talk"
                            deductCallCharge(chargeRate, "Premium hourly $actionWord with ${expert.name}")
                            hourlyBlocksCharged = neededBlocks
                        }
                    }
                }
            }
        }
    }

    private suspend fun deductCallCharge(amount: Double, description: String) {
        repository.spendOnCall(amount, description, deviceId)
    }

    fun endCall(reason: String = "Session ended.") {
        callTimerJob?.cancel()
        val duration = _callDurationSeconds.value
        val state = _currentCallState.value
        val mode = _currentCallMode.value

        val finalReason = if (reason == "Session ended.") {
            if (mode == "chat") "Chat ended by user." else "Call ended by user."
        } else reason

        if (state is CallState.Active) {
            val expert = state.expert
            val totalCalls = callHistory.value.size
            val isRandomChat = (mode == "chat" && _currentCallIsRandom.value)
            val isFreeGlobal = (totalCalls < 5) || isRandomChat
            val chargeableSeconds = if (duration > 300 && !isFreeGlobal) duration - 300 else 0
            val hoursCharged = if (chargeableSeconds == 0) 0 else ((chargeableSeconds - 1) / 3600) + 1
            val totalCost = if (isRandomChat) 0.0 else (hoursCharged * 49.0)

            _currentCallState.value = CallState.Ended(expert, duration, totalCost, finalReason)

            // Log local call or chat record
            viewModelScope.launch(Dispatchers.IO) {
                repository.logCall(
                    CallRecord(
                        expertId = expert.id,
                        expertName = expert.name,
                        avatarEmoji = expert.avatarEmoji,
                        timestamp = System.currentTimeMillis(),
                        durationSeconds = duration,
                        cost = totalCost,
                        status = if (mode == "chat") "Connected (Chat)" else "Connected (Call)"
                    )
                )
            }
        } else if (state is CallState.Connecting) {
            val expert = state.expert
            val textModeLabel = if (mode == "chat") "Chat" else "Call"
            _currentCallState.value = CallState.Ended(expert, 0, 0.0, "$textModeLabel cancelled.")
            viewModelScope.launch(Dispatchers.IO) {
                repository.logCall(
                    CallRecord(
                        expertId = expert.id,
                        expertName = expert.name,
                        avatarEmoji = expert.avatarEmoji,
                        timestamp = System.currentTimeMillis(),
                        durationSeconds = 0,
                        cost = 0.0,
                        status = if (mode == "chat") "Cancelled (Chat)" else "Cancelled (Call)"
                    )
                )
            }
        } else {
            _currentCallState.value = CallState.Idle
        }
    }

    fun resetCallState() {
        _currentCallState.value = CallState.Idle
        _callDurationSeconds.value = 0
    }

    // Call history clear
    fun clearCallHistory() {
        viewModelScope.launch(Dispatchers.IO) {
            repository.clearHistory()
        }
    }

    // Gemini API call logic in character!
    // We send a conversational turn request based on preselected triggers or text input
    fun sendUserMessageToExpert(userMessage: String) {
        val state = _currentCallState.value
        if (state !is CallState.Active) return

        val expert = state.expert
        _isGeneratingResponse.value = true
        _expertResponseText.value = "Expert is typing..."

        viewModelScope.launch(Dispatchers.IO) {
            // Build a hyper-personalized in-character prompt for Gemini using expert bio, age, category and language
            val systemInstructions = """
                You are playing a roleplay character for a phone consultation with a client. 
                Your character name is "${expert.name}", age is ${expert.age}, location is ${expert.city}, ${expert.state}. 
                Your specialty/category is "${expert.category}". 
                Your price is ₹${expert.pricePerMin}/min. 
                Your biography/intro is: "${expert.bio}".
                You speak in ${expert.language} (so if it's Hindi, speak in friendly, warm Hinglish/Hindi with a mix of English phrases, just like a real Indian friend!).
                Keep your response VERY sweet, welcoming, and warm. 
                Keep it short (max 2 sentences or under 40 words) as if you are talking in a real-time voice call.
                Never break character. Never mention you are an AI or Gemini model.
                You are a real expert consultant.
            """.trimIndent()

            val response = try {
                callGeminiAPI(userMessage, systemInstructions)
            } catch (e: Exception) {
                Log.e("OuchLiveGemini", "Error carrying call: ${e.message}", e)
                // Fallback cute response
                getFallbackResponseForExpert(expert, userMessage)
            }

            _expertResponseText.value = response
            _isGeneratingResponse.value = false
        }
    }

    private suspend fun callGeminiAPI(prompt: String, systemInstruction: String): String = withContext(Dispatchers.IO) {
        val apiKey = BuildConfig.GEMINI_API_KEY
        if (apiKey.isEmpty() || apiKey == "MY_GEMINI_API_KEY" || apiKey == "GEMINI_API_KEY") {
            Log.w("OuchLiveGemini", "Gemini API key is not configured or is key placeholder. Using locally simulated responses.")
            throw IllegalStateException("API Key missing")
        }

        val url = "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash:generateContent?key=$apiKey"
        val requestJson = JSONObject().apply {
            put("contents", JSONObject().apply {
                put("parts", JSONObject().apply {
                    put("text", prompt)
                })
            })
            put("systemInstruction", JSONObject().apply {
                put("parts", JSONObject().apply {
                    put("text", systemInstruction)
                })
            })
            // Fast low temperature for consistent roleplay
            put("generationConfig", JSONObject().apply {
                put("temperature", 0.7)
                put("maxOutputTokens", 120)
            })
        }

        val body = requestJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
        val request = Request.Builder()
            .url(url)
            .post(body)
            .build()

            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw Exception("Unsuccessful API call: ${response.code} ${response.message}")
                }
                val rawBody = response.body?.string() ?: throw Exception("Empty body")
                val responseJson = JSONObject(rawBody)
                val text = responseJson
                    .getJSONArray("candidates")
                    .getJSONObject(0)
                    .getJSONObject("content")
                    .getJSONArray("parts")
                    .getJSONObject(0)
                    .getString("text")
                text?.trim() ?: "Aapne bilkul sahi kaha. Aur bataiye, kya chal raha hai?"
            }
    }

    private fun getFallbackResponseForExpert(expert: Expert, msg: String): String {
        val lower = msg.lowercase()
        return when {
            lower.contains("hello") || lower.contains("hi") || lower.contains("hey") -> {
                if (expert.language.contains("Hindi", ignoreCase = true)) {
                    "Hello! Kaise ho aap? Boht khushi hui aapse connect hoke. Dil ki koi bhi baat share kar sakte ho!"
                } else {
                    "Hi there! Lovely to talk to you. What's on your mind today? I am here to listen."
                }
            }
            lower.contains("problem") || lower.contains("tension") || lower.contains("stress") || lower.contains("sad") -> {
                if (expert.language.contains("Hindi", ignoreCase = true)) {
                    "Oh, bilkul mat ghabrao. Har samasya ka hal hotat hai. Mujhse dil kholke baat karo, sab theek hoga!"
                } else {
                    "Don't worry at all. Life has its ups and downs. Tell me all about it, we will work it out together!"
                }
            }
            lower.contains("marriage") || lower.contains("shaadi") || lower.contains("partner") -> {
                "Shaadi aur rishte ka decision bohot khas hai. Isme patience chahiye. Aapke partner ke baare mein detail se bataiye?"
            }
            lower.contains("money") || lower.contains("earn") || lower.contains("charge") -> {
                "Aapki success me hi meri khushi hai. Confidence rakhiye aur hard work kariye, paise aur career dono badiya chalenge."
            }
            else -> {
                if (expert.language.contains("Hindi", ignoreCase = true)) {
                    "Aapki batein bohot pyaari hain. Please aur batayein, main dhyan se sun rahi hoon!"
                } else {
                    "That's so interesting! Please tell me more, I am listening very carefully."
                }
            }
        }
    }
}
