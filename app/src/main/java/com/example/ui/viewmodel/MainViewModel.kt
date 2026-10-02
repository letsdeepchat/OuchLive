package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.data.AiCompanions
import com.example.data.AiException
import com.example.data.AppDatabase
import com.example.data.ChatMessage
import com.example.data.GeminiClient
import com.example.data.UserProfile
import com.example.domain.AgeGate
import com.example.domain.SafetyFilter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Calendar

sealed interface Session {
    data object Loading : Session
    data object SignedOut : Session
    data class Active(val profile: UserProfile) : Session
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val db = AppDatabase.get(application)
    private val profileDao = db.profileDao()
    private val messageDao = db.messageDao()
    private val gemini = GeminiClient(BuildConfig.GEMINI_API_KEY)

    val session: StateFlow<Session> = profileDao.observe()
        .map { if (it == null) Session.SignedOut else Session.Active(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, Session.Loading)

    val latestMessages: StateFlow<Map<String, ChatMessage>> = messageDao.observeLatest()
        .map { list -> list.associateBy { it.companionId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    private val _replyingTo = MutableStateFlow<String?>(null)
    val replyingTo: StateFlow<String?> = _replyingTo.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    fun messages(companionId: String): Flow<List<ChatMessage>> = messageDao.observe(companionId)

    fun clearError() {
        _error.value = null
    }

    fun register(nickname: String, birthDate: String): String? {
        val name = nickname.trim()
        if (name.length !in 2..20) return "Nickname must be 2 to 20 characters."
        val dob = AgeGate.parse(birthDate) ?: return "Enter your birth date as DD/MM/YYYY."
        val now = Calendar.getInstance()
        val adult = AgeGate.isAdult(
            dob,
            now.get(Calendar.YEAR),
            now.get(Calendar.MONTH) + 1,
            now.get(Calendar.DAY_OF_MONTH)
        )
        if (!adult) return "You must be ${AgeGate.MIN_AGE} or older to use OuchLive."
        viewModelScope.launch {
            profileDao.upsert(UserProfile(nickname = name, birthDate = birthDate.trim()))
        }
        return null
    }

    fun updateNickname(nickname: String): String? {
        val name = nickname.trim()
        if (name.length !in 2..20) return "Nickname must be 2 to 20 characters."
        viewModelScope.launch {
            profileDao.get()?.let { profileDao.upsert(it.copy(nickname = name)) }
        }
        return null
    }

    fun setDarkMode(enabled: Boolean) {
        viewModelScope.launch {
            profileDao.get()?.let { profileDao.upsert(it.copy(darkMode = enabled)) }
        }
    }

    fun setBlockScreenshots(enabled: Boolean) {
        viewModelScope.launch {
            profileDao.get()?.let { profileDao.upsert(it.copy(blockScreenshots = enabled)) }
        }
    }

    fun clearConversation(companionId: String) {
        viewModelScope.launch { messageDao.clear(companionId) }
    }

    fun deleteAllData() {
        viewModelScope.launch {
            messageDao.clearAll()
            profileDao.clear()
        }
    }

    fun send(companionId: String, raw: String) {
        val text = SafetyFilter.sanitizeInput(raw)
        val companion = AiCompanions.byId(companionId)
        if (text.isEmpty() || companion == null || _replyingTo.value != null) return
        _replyingTo.value = companionId
        viewModelScope.launch {
            try {
                messageDao.insert(ChatMessage(companionId = companionId, role = ChatMessage.ROLE_USER, text = text))
                if (SafetyFilter.isCrisis(text)) {
                    messageDao.insert(
                        ChatMessage(companionId = companionId, role = ChatMessage.ROLE_MODEL, text = SafetyFilter.CRISIS_REPLY)
                    )
                    return@launch
                }
                val history = messageDao.recent(companionId, GeminiClient.HISTORY_LIMIT).reversed()
                gemini.reply(companion, history)
                    .onSuccess {
                        messageDao.insert(
                            ChatMessage(companionId = companionId, role = ChatMessage.ROLE_MODEL, text = it)
                        )
                    }
                    .onFailure { _error.value = errorMessage(it) }
            } finally {
                _replyingTo.value = null
            }
        }
    }

    private fun errorMessage(t: Throwable): String = when ((t as? AiException)?.kind) {
        AiException.Kind.NOT_CONFIGURED -> "The AI service is not configured."
        AiException.Kind.RATE_LIMITED -> "Too many requests. Please wait a moment and try again."
        AiException.Kind.NETWORK -> "Couldn't reach the AI. Check your connection and try again."
        AiException.Kind.REJECTED -> "That message couldn't be answered. Try rephrasing it."
        else -> "The AI service had a problem. Please try again."
    }
}
