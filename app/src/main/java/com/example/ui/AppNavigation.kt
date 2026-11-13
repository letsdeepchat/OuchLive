package com.example.ui

import android.app.Activity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Podcasts
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.data.AiCompanions
import com.example.payments.RazorpayCheckout
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.OnboardingScreen
import com.example.ui.screens.ProfileScreen
import com.example.ui.screens.RecentsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.WalletScreen
import com.example.ui.screens.live.LiveHomeScreen
import com.example.ui.screens.live.LiveSetupScreen
import com.example.ui.screens.live.MatchmakingScreen
import com.example.ui.screens.live.SessionEndedScreen
import com.example.ui.screens.live.SessionScreen
import com.example.ui.viewmodel.LiveState
import com.example.ui.viewmodel.LiveViewModel
import com.example.ui.viewmodel.MainViewModel
import com.example.ui.viewmodel.Session
import com.example.ui.viewmodel.TopUpState
import com.example.ui.viewmodel.WalletViewModel

@Composable
fun AppNavigation(vm: MainViewModel) {
    val session by vm.session.collectAsStateWithLifecycle()
    when (val s = session) {
        Session.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        Session.SignedOut -> OnboardingScreen(onRegister = vm::register)
        is Session.Active -> ActiveNavigation(vm, s)
    }
}

private enum class Tab(val route: String, val label: String, val icon: ImageVector) {
    LIVE("live", "Live", Icons.Default.Podcasts),
    COMPANIONS("home", "AI", Icons.Default.AutoAwesome),
    RECENTS("recents", "Recents", Icons.Default.History),
    WALLET("wallet", "Wallet", Icons.Default.AccountBalanceWallet),
    PROFILE("profile", "Profile", Icons.Default.Person)
}

@Composable
private fun ActiveNavigation(vm: MainViewModel, session: Session.Active) {
    val live: LiveViewModel = viewModel()
    val liveState by live.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val message by live.message.collectAsStateWithLifecycle()
    val nav = rememberNavController()
    var pendingTab by remember { mutableStateOf<Tab?>(null) }

    LaunchedEffect(message) {
        message?.let {
            live.consumeMessage()
            snackbar.showSnackbar(it)
        }
    }

    // While searching, waiting on a code or in a session, that screen takes over: no tabs, no way to wander off.
    when (val s = liveState) {
        is LiveState.Searching, is LiveState.WaitingForCode -> {
            Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { p ->
                Box(Modifier.padding(p)) {
                    val account by live.account.collectAsStateWithLifecycle()
                    MatchmakingScreen(s, account?.country ?: "", onCancel = live::cancelSearch)
                }
            }
            return
        }
        is LiveState.InSession -> {
            val rtc by live.rtc.collectAsStateWithLifecycle()
            Box {
                SessionScreen(
                    state = s,
                    rtc = rtc,
                    onSend = live::sendChat,
                    onTyping = live::typing,
                    onEnd = live::leave,
                    onNext = live::next,
                    onReport = live::report
                )
                SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp))
            }
            return
        }
        is LiveState.Ended -> {
            SessionEndedScreen(
                state = s,
                onNext = live::next,
                onDone = live::dismissEnded,
                onAddMoney = {
                    pendingTab = Tab.WALLET
                    live.dismissEnded()
                }
            )
            return
        }
        LiveState.Idle -> Unit
    }

    LaunchedEffect(pendingTab) {
        pendingTab?.let {
            pendingTab = null
            nav.navigateTab(it)
        }
    }

    val backStack by nav.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route
    val showBar = Tab.entries.any { it.route == currentRoute }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (showBar) {
                NavigationBar {
                    Tab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = currentRoute == tab.route,
                            onClick = { nav.navigateTab(tab) },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { Text(tab.label) }
                        )
                    }
                }
            }
        }
    ) { padding ->
        NavHost(navController = nav, startDestination = Tab.LIVE.route, modifier = Modifier.padding(bottom = padding.calculateBottomPadding())) {
            composable(Tab.LIVE.route) { LiveTab(live, onOpenWallet = { nav.navigateTab(Tab.WALLET) }) }
            composable(Tab.COMPANIONS.route) { CompanionsTab(vm, session, nav) }
            composable(Tab.RECENTS.route) {
                val calls by live.recentCalls.collectAsStateWithLifecycle()
                RecentsScreen(calls = calls, onClear = live::clearRecents)
            }
            composable(Tab.WALLET.route) { WalletTab(live, session.profile.nickname) }
            composable(Tab.PROFILE.route) {
                val account by live.account.collectAsStateWithLifecycle()
                val balance by live.balancePaise.collectAsStateWithLifecycle()
                ProfileScreen(
                    profile = session.profile,
                    account = account,
                    balancePaise = balance,
                    onUpdateLive = { identity, country, done -> live.updateLiveProfile(null, identity, country, done) },
                    onOpenWallet = { nav.navigateTab(Tab.WALLET) },
                    onOpenSettings = { nav.navigate("settings") }
                )
            }
            composable("chat/{id}", arguments = listOf(navArgument("id") { type = NavType.StringType })) { entry ->
                AiChatRoute(vm, entry.arguments?.getString("id"), onBack = { nav.popBackStack() })
            }
            composable("settings") {
                SettingsScreen(
                    profile = session.profile,
                    onSaveNickname = { name ->
                        vm.updateNickname(name).also { error ->
                            if (error == null && live.account.value != null) live.updateLiveProfile(name.trim(), null, null)
                        }
                    },
                    onDarkMode = vm::setDarkMode,
                    onBlockScreenshots = vm::setBlockScreenshots,
                    onDeleteAll = {
                        live.deleteLiveAccount()
                        vm.deleteAllData()
                    },
                    onBack = { nav.popBackStack() }
                )
            }
        }
    }
}

private fun NavHostController.navigateTab(tab: Tab) {
    navigate(tab.route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
private fun LiveTab(live: LiveViewModel, onOpenWallet: () -> Unit) {
    val loaded by live.accountLoaded.collectAsStateWithLifecycle()
    val account by live.account.collectAsStateWithLifecycle()
    val config by live.config.collectAsStateWithLifecycle()
    val balance by live.balancePaise.collectAsStateWithLifecycle()
    val socketState by live.socketState.collectAsStateWithLifecycle()
    val busy by live.busy.collectAsStateWithLifecycle()

    if (!live.configured) {
        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Card {
                Column(Modifier.padding(20.dp)) {
                    Text("Live chat isn't set up in this build", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Set LIVE_SERVER_URL in .env to your OuchLive server's https:// address and rebuild. See server/README.md.",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }
        }
        return
    }
    if (!loaded) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    val acc = account
    if (acc == null) {
        LiveSetupScreen(
            suggestedCountry = remember { live.suggestedCountry() },
            signupCreditPaise = config?.signupCreditPaise,
            busy = busy,
            onCreate = live::setUp
        )
        return
    }
    LaunchedEffect(Unit) { live.refreshBalance() }
    LiveHomeScreen(
        account = acc,
        balancePaise = balance,
        config = config,
        socketState = socketState,
        onSearch = live::search,
        onCreateCode = live::createCode,
        onJoinCode = live::joinCode,
        onOpenWallet = onOpenWallet,
        onPermissionDenied = live::showMessage
    )
}

@Composable
private fun WalletTab(live: LiveViewModel, nickname: String) {
    val wallet: WalletViewModel = viewModel()
    val activity = LocalContext.current as? Activity
    val account by live.account.collectAsStateWithLifecycle()
    val balance by wallet.balancePaise.collectAsStateWithLifecycle()
    val entries by wallet.entries.collectAsStateWithLifecycle()
    val loading by wallet.loading.collectAsStateWithLifecycle()
    val loadError by wallet.loadError.collectAsStateWithLifecycle()
    val config by live.config.collectAsStateWithLifecycle()
    val topUp by wallet.topUp.collectAsStateWithLifecycle()

    LaunchedEffect(account?.userId) { wallet.refresh() }
    LaunchedEffect(balance) { balance?.let(live::setBalance) }
    LaunchedEffect(topUp) {
        val t = topUp
        if (t is TopUpState.OpenCheckout) {
            if (activity == null) {
                wallet.checkoutFailedToOpen("Couldn't open the payment screen.")
            } else {
                try {
                    RazorpayCheckout.open(activity, t.order, nickname)
                    wallet.checkoutOpened(t.order)
                } catch (e: Exception) {
                    wallet.checkoutFailedToOpen("Couldn't open the payment screen. Please try again.")
                }
            }
        }
    }

    WalletScreen(
        balancePaise = balance,
        entries = entries,
        loading = loading,
        loadError = loadError,
        config = config,
        topUp = topUp,
        hasAccount = account != null,
        onRefresh = wallet::refresh,
        onPay = wallet::startTopUp,
        onDismissTopUp = wallet::dismissTopUp
    )
}

@Composable
private fun CompanionsTab(vm: MainViewModel, session: Session.Active, nav: NavHostController) {
    val latest by vm.latestMessages.collectAsStateWithLifecycle()
    HomeScreen(
        nickname = session.profile.nickname,
        latest = latest,
        onOpenChat = { nav.navigate("chat/$it") },
        onOpenSettings = { nav.navigate("settings") }
    )
}

@Composable
private fun AiChatRoute(vm: MainViewModel, id: String?, onBack: () -> Unit) {
    val companion = id?.let(AiCompanions::byId)
    if (companion == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val replyingTo by vm.replyingTo.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val messages by remember(companion.id) { vm.messages(companion.id) }.collectAsStateWithLifecycle(initialValue = emptyList())
    ChatScreen(
        companion = companion,
        messages = messages,
        replying = replyingTo == companion.id,
        error = error,
        onSend = { vm.send(companion.id, it) },
        onClearConversation = { vm.clearConversation(companion.id) },
        onErrorShown = vm::clearError,
        onBack = onBack
    )
}
