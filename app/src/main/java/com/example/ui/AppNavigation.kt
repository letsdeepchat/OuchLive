package com.example.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.data.AiCompanions
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.OnboardingScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.viewmodel.MainViewModel
import com.example.ui.viewmodel.Session

@Composable
fun AppNavigation(vm: MainViewModel) {
    val session by vm.session.collectAsStateWithLifecycle()
    when (val s = session) {
        Session.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        Session.SignedOut -> OnboardingScreen(onRegister = vm::register)
        is Session.Active -> ActiveNavigation(vm, s)
    }
}

@Composable
private fun ActiveNavigation(vm: MainViewModel, session: Session.Active) {
    val nav = rememberNavController()
    val latest by vm.latestMessages.collectAsStateWithLifecycle()
    val replyingTo by vm.replyingTo.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()

    NavHost(navController = nav, startDestination = "home") {
        composable("home") {
            HomeScreen(
                nickname = session.profile.nickname,
                latest = latest,
                onOpenChat = { nav.navigate("chat/$it") },
                onOpenSettings = { nav.navigate("settings") }
            )
        }
        composable("chat/{id}", arguments = listOf(navArgument("id") { type = NavType.StringType })) { entry ->
            val companion = entry.arguments?.getString("id")?.let(AiCompanions::byId)
            if (companion == null) {
                LaunchedEffect(Unit) { nav.popBackStack() }
            } else {
                val messages by remember(companion.id) { vm.messages(companion.id) }
                    .collectAsStateWithLifecycle(initialValue = emptyList())
                ChatScreen(
                    companion = companion,
                    messages = messages,
                    replying = replyingTo == companion.id,
                    error = error,
                    onSend = { vm.send(companion.id, it) },
                    onClearConversation = { vm.clearConversation(companion.id) },
                    onErrorShown = vm::clearError,
                    onBack = { nav.popBackStack() }
                )
            }
        }
        composable("settings") {
            SettingsScreen(
                profile = session.profile,
                onSaveNickname = vm::updateNickname,
                onDarkMode = vm::setDarkMode,
                onBlockScreenshots = vm::setBlockScreenshots,
                onDeleteAll = vm::deleteAllData,
                onBack = { nav.popBackStack() }
            )
        }
    }
}
