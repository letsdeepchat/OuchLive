package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AppDatabase
import com.example.data.UserProfile
import com.example.domain.AgeGate
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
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

    val session: StateFlow<Session> = profileDao.observe()
        .map { if (it == null) Session.SignedOut else Session.Active(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, Session.Loading)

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

    fun deleteAllData() {
        viewModelScope.launch {
            profileDao.clear()
        }
    }
}
