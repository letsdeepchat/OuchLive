package com.example

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.payments.CheckoutResult
import com.example.payments.PaymentBridge
import com.example.payments.RazorpayCheckout
import com.example.ui.AppNavigation
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.MainViewModel
import com.example.ui.viewmodel.Session
import com.razorpay.PaymentData
import com.razorpay.PaymentResultWithDataListener

class MainActivity : ComponentActivity(), PaymentResultWithDataListener {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        RazorpayCheckout.preload(this)
        setContent {
            val vm: MainViewModel = viewModel()
            val session by vm.session.collectAsStateWithLifecycle()
            val profile = (session as? Session.Active)?.profile
            val dark = profile?.darkMode ?: isSystemInDarkTheme()
            // BuildConfig.SCREENSHOT_BLOCKING is the master switch; the Settings toggle applies only when it's on.
            val secure = BuildConfig.SCREENSHOT_BLOCKING && (profile?.blockScreenshots ?: true)

            LaunchedEffect(secure) {
                if (secure) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }

            MyApplicationTheme(darkTheme = dark) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    AppNavigation(vm)
                }
            }
        }
    }

    // Razorpay Checkout reports here. This is only a hint: the wallet is credited by the
    // server after it verifies the payment with Razorpay (see WalletViewModel).
    override fun onPaymentSuccess(razorpayPaymentId: String?, data: PaymentData?) {
        val orderId = data?.orderId
        val paymentId = data?.paymentId ?: razorpayPaymentId
        val signature = data?.signature
        if (orderId != null && paymentId != null && signature != null) {
            PaymentBridge.publish(CheckoutResult.Completed(orderId, paymentId, signature))
        } else {
            PaymentBridge.publish(CheckoutResult.NotCompleted(orderId, cancelled = false, description = "Missing payment details"))
        }
    }

    override fun onPaymentError(code: Int, response: String?, data: PaymentData?) {
        PaymentBridge.publish(CheckoutResult.NotCompleted(data?.orderId, cancelled = RazorpayCheckout.isCancelled(code), description = response))
    }
}
