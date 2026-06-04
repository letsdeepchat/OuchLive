package com.example

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.ui.screens.*
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.OuchLiveViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // FLAG_SECURE is disabled by default in development mode so that the AI Studio web streaming preview
        // doesn't display a black screen (since web streaming uses virtual-capture displays).
        // For production release, uncomment the block below:
        /*
        window.setFlags(
            android.view.WindowManager.LayoutParams.FLAG_SECURE,
            android.view.WindowManager.LayoutParams.FLAG_SECURE
        )
        */
        
        enableEdgeToEdge()

        setContent {
            val viewModel: OuchLiveViewModel = viewModel()
            val isDarkMode by viewModel.isDarkMode.collectAsState()

            MyApplicationTheme(darkTheme = isDarkMode) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    val navController = rememberNavController()

                    NavHost(
                        navController = navController,
                        startDestination = "home"
                    ) {
                        composable("home") {
                            HomeScreen(navController = navController, viewModel = viewModel)
                        }

                        composable("wallet") {
                            WalletScreen(navController = navController, viewModel = viewModel)
                        }

                        composable("profile") {
                            ProfileScreen(navController = navController, viewModel = viewModel)
                        }

                        composable("edit_profile") {
                            EditProfileScreen(navController = navController, viewModel = viewModel)
                        }

                        composable("settings") {
                            SettingsScreen(navController = navController, viewModel = viewModel)
                        }

                        composable("recents") {
                            RecentsScreen(navController = navController, viewModel = viewModel)
                        }

                        composable("promo") {
                            PromoScreen(navController = navController, viewModel = viewModel)
                        }

                        composable(
                            route = "calling/{expertId}?mode={mode}&isRandom={isRandom}",
                            arguments = listOf(
                                navArgument("expertId") { type = NavType.StringType },
                                navArgument("mode") { type = NavType.StringType; defaultValue = "call" },
                                navArgument("isRandom") { type = NavType.BoolType; defaultValue = false }
                            )
                        ) { backStackEntry ->
                            val expertId = backStackEntry.arguments?.getString("expertId") ?: "expert_manya"
                            val mode = backStackEntry.arguments?.getString("mode") ?: "call"
                            val isRandom = backStackEntry.arguments?.getBoolean("isRandom") ?: false
                            CallingScreen(
                                navController = navController,
                                viewModel = viewModel,
                                expertId = expertId,
                                isRandom = isRandom,
                                mode = mode
                            )
                        }
                    }
                }
            }
        }
    }
}
