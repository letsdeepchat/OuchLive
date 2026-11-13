package com.example.payments

import android.app.Activity
import com.example.live.PaymentOrder
import com.razorpay.Checkout
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import org.json.JSONArray
import org.json.JSONObject

/** What the gateway's checkout reported on the phone. A hint to verify, never proof of payment. */
sealed interface CheckoutResult {
    data class Completed(val orderId: String, val paymentId: String, val signature: String) : CheckoutResult
    data class NotCompleted(val orderId: String?, val cancelled: Boolean, val description: String?) : CheckoutResult
}

/** Carries checkout results from the activity callback to whoever started the payment. */
object PaymentBridge {
    private val _results = MutableSharedFlow<CheckoutResult>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val results: SharedFlow<CheckoutResult> = _results.asSharedFlow()

    fun publish(result: CheckoutResult) {
        _results.tryEmit(result)
    }
}

object RazorpayCheckout {
    fun preload(activity: Activity) {
        runCatching { Checkout.preload(activity.applicationContext) }
    }

    /**
     * Opens Razorpay Checkout for a server-created order, with UPI shown first. On Android,
     * choosing a UPI app hands off to it (Google Pay, PhonePe, Paytm, BHIM...) and returns here.
     */
    fun open(activity: Activity, order: PaymentOrder, nickname: String) {
        val checkout = Checkout()
        checkout.setKeyID(order.publicKey)
        val upiBlock = JSONObject()
            .put("name", "Pay using UPI")
            .put("instruments", JSONArray().put(JSONObject().put("method", "upi")))
        val options = JSONObject()
            .put("name", "OuchLive")
            .put("description", "Wallet top-up")
            .put("order_id", order.orderId)
            .put("currency", "INR")
            .put("amount", order.amountPaise)
            .put("theme", JSONObject().put("color", "#7C3AED"))
            .put("prefill", JSONObject().put("name", nickname))
            .put("retry", JSONObject().put("enabled", true).put("max_count", 3))
            .put(
                "config",
                JSONObject().put(
                    "display",
                    JSONObject()
                        .put("blocks", JSONObject().put("upi", upiBlock))
                        .put("sequence", JSONArray().put("block.upi"))
                        .put("preferences", JSONObject().put("show_default_blocks", true))
                )
            )
        checkout.open(activity, options)
    }

    fun isCancelled(code: Int) = code == Checkout.PAYMENT_CANCELED
}
