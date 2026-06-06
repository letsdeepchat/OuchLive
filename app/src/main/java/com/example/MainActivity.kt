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

class MainActivity : ComponentActivity(), com.razorpay.PaymentResultListener {

    private var razorpaySuccessCallback: ((String?) -> Unit)? = null
    private var razorpayFailureCallback: ((Int, String?) -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // Pre-load Razorpay checkout early for instant starting when selected from dynamic checkout paths
        try {
            com.razorpay.Checkout.preload(applicationContext)
        } catch (e: Exception) {
            e.printStackTrace()
        }
        
        // FLAG_SECURE prevents capturing screenshots and screen recordings on physical devices.
        // It is commented out in this web development sandbox so the browser streaming preview doesn't show a black screen.
        // For production release, simply uncomment the block below:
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
                    val incomingCallSession by viewModel.incomingCallSession.collectAsState()

                    androidx.compose.runtime.LaunchedEffect(incomingCallSession) {
                        incomingCallSession?.let { invite ->
                            navController.navigate("calling/${invite.senderId}?mode=${invite.mode}&isRandom=true")
                            viewModel.clearIncomingCallSignal()
                        }
                    }

                    NavHost(
                        navController = navController,
                        startDestination = "splash"
                    ) {
                        composable("splash") {
                            SplashScreen(
                                onSplashComplete = {
                                    navController.navigate("home") {
                                        popUpTo("splash") { inclusive = true }
                                    }
                                }
                            )
                        }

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

    fun startRazorpayPayment(
        amountInInr: Double,
        nickname: String,
        email: String,
        phone: String,
        onSuccess: (String?) -> Unit,
        onFailure: (Int, String?) -> Unit
    ) {
        this.razorpaySuccessCallback = onSuccess
        this.razorpayFailureCallback = onFailure

        val checkout = com.razorpay.Checkout()
        var rzpKey = BuildConfig.RAZORPAY_KEY_ID
        if (rzpKey.isEmpty() || rzpKey == "MY_RAZORPAY_KEY_ID") {
            rzpKey = "rzp_test_3zS9v5H297t38S" // Default Razorpay public testing sandbox credential
        }
        checkout.setKeyID(rzpKey)
        try {
            val options = org.json.JSONObject()
            options.put("name", "OuchLive")
            options.put("description", "Secure Wallet Recharge")
            options.put("image", "https://s3.amazonaws.com/rzp-mobile/images/rzp.png")
            options.put("theme.color", "#7C3AED")
            options.put("currency", "INR")
            // Razorpay takes amount in paise (Rs 1 = 100 paise)
            options.put("amount", (amountInInr * 100).toInt())
            
            // Prefill options to speed up payment for the user
            val prefill = org.json.JSONObject()
            prefill.put("email", email.ifEmpty { "hitslocation@gmail.com" })
            prefill.put("contact", phone.ifEmpty { "+919999999999" })
            prefill.put("name", nickname.ifEmpty { "OuchLive User" })
            options.put("prefill", prefill)

            checkout.open(this, options)
        } catch (e: Exception) {
            android.widget.Toast.makeText(this, "Error starting Razorpay checkout: ${e.message}", android.widget.Toast.LENGTH_LONG).show()
            onFailure(-1, e.message)
        }
    }

    override fun onPaymentSuccess(razorpayPaymentId: String?) {
        runOnUiThread {
            android.widget.Toast.makeText(this, "Payment Successful: $razorpayPaymentId", android.widget.Toast.LENGTH_LONG).show()
            razorpaySuccessCallback?.invoke(razorpayPaymentId)
        }
    }

    override fun onPaymentError(errorCode: Int, description: String?) {
        runOnUiThread {
            android.widget.Toast.makeText(this, "Payment Failed ($errorCode): $description", android.widget.Toast.LENGTH_LONG).show()
            razorpayFailureCallback?.invoke(errorCode, description)
        }
    }
}
