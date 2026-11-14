package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.live.LedgerEntry
import com.example.live.LiveServices
import com.example.live.Money
import com.example.live.PaymentOrder
import com.example.live.PaymentStatus
import com.example.live.TopUpOrder
import com.example.payments.CheckoutErrors
import com.example.payments.CheckoutResult
import com.example.payments.PaymentBridge
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface TopUpState {
    data object Idle : TopUpState
    data object CreatingOrder : TopUpState
    /** The UI should open the gateway checkout for this order, then call [WalletViewModel.checkoutOpened]. */
    data class OpenCheckout(val order: PaymentOrder) : TopUpState
    data class InCheckout(val order: PaymentOrder) : TopUpState
    data class Verifying(val order: PaymentOrder) : TopUpState
    /** Paid on the phone but the gateway hasn't confirmed capture yet. Credited when it does. */
    data class Pending(val order: PaymentOrder) : TopUpState
    data class Credited(val amountPaise: Long) : TopUpState
    data class Failed(val message: String) : TopUpState
}

class WalletViewModel(application: Application) : AndroidViewModel(application) {
    private val services = LiveServices.get(application)
    private val api = services.api
    private val accountDao = services.db.liveAccountDao()

    private val _balance = MutableStateFlow<Long?>(null)
    val balancePaise: StateFlow<Long?> = _balance.asStateFlow()

    private val _entries = MutableStateFlow<List<LedgerEntry>>(emptyList())
    val entries: StateFlow<List<LedgerEntry>> = _entries.asStateFlow()

    private val _orders = MutableStateFlow<List<TopUpOrder>>(emptyList())
    /** Top-up attempts with their status (paid, failed, not finished). */
    val orders: StateFlow<List<TopUpOrder>> = _orders.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    private val _loadError = MutableStateFlow<String?>(null)
    val loadError: StateFlow<String?> = _loadError.asStateFlow()

    private val _topUp = MutableStateFlow<TopUpState>(TopUpState.Idle)
    val topUp: StateFlow<TopUpState> = _topUp.asStateFlow()

    private var pollJob: Job? = null

    init {
        viewModelScope.launch { PaymentBridge.results.collect(::onCheckoutResult) }
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            val token = accountDao.get()?.token ?: return@launch
            _loading.value = true
            api.wallet(token)
                .onSuccess { w ->
                    _balance.value = w.balancePaise
                    _entries.value = w.entries
                    _orders.value = w.orders
                    _loadError.value = null
                }
                .onFailure { _loadError.value = it.message }
            _loading.value = false
        }
    }

    fun startTopUp(amountPaise: Long) {
        if (_topUp.value !is TopUpState.Idle && _topUp.value !is TopUpState.Failed && _topUp.value !is TopUpState.Credited) return
        viewModelScope.launch {
            val token = accountDao.get()?.token ?: run {
                _topUp.value = TopUpState.Failed("Set up live chat first.")
                return@launch
            }
            _topUp.value = TopUpState.CreatingOrder
            api.createOrder(token, amountPaise)
                .onSuccess { _topUp.value = TopUpState.OpenCheckout(it) }
                .onFailure { _topUp.value = TopUpState.Failed(it.message ?: "Couldn't start the payment.") }
        }
    }

    fun checkoutOpened(order: PaymentOrder) {
        _topUp.value = TopUpState.InCheckout(order)
    }

    fun checkoutFailedToOpen(message: String) {
        _topUp.value = TopUpState.Failed(message)
    }

    fun dismissTopUp() {
        if (_topUp.value is TopUpState.Credited || _topUp.value is TopUpState.Failed || _topUp.value is TopUpState.Pending) {
            _topUp.value = TopUpState.Idle
        }
    }

    private fun currentOrder(): PaymentOrder? = when (val s = _topUp.value) {
        is TopUpState.OpenCheckout -> s.order
        is TopUpState.InCheckout -> s.order
        is TopUpState.Verifying -> s.order
        is TopUpState.Pending -> s.order
        else -> null
    }

    private fun onCheckoutResult(result: CheckoutResult) {
        val order = currentOrder() ?: return
        when (result) {
            is CheckoutResult.Completed -> {
                if (result.orderId != order.orderId) return
                _topUp.value = TopUpState.Verifying(order)
                viewModelScope.launch {
                    val token = accountDao.get()?.token ?: return@launch
                    api.confirmPayment(token, order.orderId, result.paymentId, result.signature)
                        .onSuccess { (status, balance) ->
                            _balance.value = balance
                            if (status == PaymentStatus.CREDITED) credited(order) else waitForCapture(order)
                        }
                        // A network error here doesn't mean the payment failed: keep checking with the server.
                        .onFailure { e ->
                            if ((e as? com.example.live.LiveApiException)?.code == "payment_not_verified") {
                                _topUp.value = TopUpState.Failed(e.message ?: "Payment couldn't be verified.")
                            } else {
                                waitForCapture(order)
                            }
                        }
                }
            }
            is CheckoutResult.NotCompleted -> {
                val why = CheckoutErrors.describe(result.description)
                _topUp.value = TopUpState.Failed(
                    if (result.cancelled) "Payment cancelled. You weren't charged."
                    else (why?.let { "$it. " } ?: "The payment didn't go through. ") +
                        "If money left your account, it will show here once your bank confirms it, or be refunded."
                )
                refresh()
                // UPI apps sometimes return before the bank confirms. Check quietly a couple of times.
                lateCheck(order)
            }
        }
    }

    private fun credited(order: PaymentOrder) {
        _topUp.value = TopUpState.Credited(order.amountPaise)
        refresh()
    }

    /** Polls the server (which hears from the gateway's webhook) until the payment is captured. */
    private fun waitForCapture(order: PaymentOrder) {
        _topUp.value = TopUpState.Pending(order)
        pollJob?.cancel()
        pollJob = viewModelScope.launch {
            val token = accountDao.get()?.token ?: return@launch
            repeat(40) {
                delay(3_000)
                api.orderStatus(token, order.orderId).onSuccess { (status, balance) ->
                    _balance.value = balance
                    if (status == "paid") {
                        credited(order)
                        return@launch
                    }
                }
            }
            // Still pending after two minutes: leave the state so the person knows to check back.
        }
    }

    private fun lateCheck(order: PaymentOrder) {
        viewModelScope.launch {
            val token = accountDao.get()?.token ?: return@launch
            for (wait in listOf(5_000L, 20_000L)) {
                delay(wait)
                val paid = api.orderStatus(token, order.orderId).getOrNull()?.first == "paid"
                if (paid) {
                    _topUp.value = TopUpState.Credited(order.amountPaise)
                    refresh()
                    return@launch
                }
            }
        }
    }

    fun describe(amountPaise: Long) = Money.format(amountPaise)
}
