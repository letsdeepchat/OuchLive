package com.example.live

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException

/** A failed call to the OuchLive server, with a message that can be shown as-is. */
class LiveApiException(val code: String, message: String, val httpStatus: Int = 0) : Exception(message)

data class RemoteUser(
    val id: String,
    val nickname: String,
    val birthDate: String,
    val identity: Identity?,
    val country: String,
    val balancePaise: Long
)

data class LedgerEntry(val id: Long, val amountPaise: Long, val kind: String, val note: String, val createdAt: Long)

/** A top-up attempt: "created" (not finished), "paid" or "failed". */
data class TopUpOrder(val orderId: String, val amountPaise: Long, val status: String, val createdAt: Long, val updatedAt: Long)

data class WalletData(val balancePaise: Long, val entries: List<LedgerEntry>, val orders: List<TopUpOrder>)

data class ServerConfig(
    val ratesPaisePerMinute: Map<LiveMode, Long>,
    val signupCreditPaise: Long,
    val paymentsEnabled: Boolean,
    val topupPacksPaise: List<Long>,
    val topupMinPaise: Long,
    val topupMaxPaise: Long
)

data class PaymentOrder(val orderId: String, val amountPaise: Long, val provider: String, val publicKey: String)

enum class PaymentStatus { CREDITED, PENDING }

/** REST client for server/. Every call runs on the IO dispatcher and returns Result. */
class LiveApi(
    private val baseUrl: String,
    private val http: OkHttpClient,
    /** Only the end-to-end tests talk to a local http:// server; the app always needs HTTPS. */
    private val allowCleartextForTests: Boolean = false
) {

    /** Live features need an HTTPS server URL in .env (LIVE_SERVER_URL). Cleartext is disabled app-wide. */
    val configured: Boolean
        get() = baseUrl.startsWith("https://") || (allowCleartextForTests && baseUrl.startsWith("http://"))

    private val json = "application/json; charset=utf-8".toMediaType()

    private suspend fun call(method: String, path: String, token: String?, body: JSONObject? = null): JSONObject =
        withContext(Dispatchers.IO) {
            if (!configured) throw LiveApiException("not_configured", "Live features aren't set up in this build.")
            val builder = Request.Builder().url(baseUrl.trimEnd('/') + path)
            token?.let { builder.header("Authorization", "Bearer $it") }
            val reqBody = body?.toString()?.toRequestBody(json)
            builder.method(method, reqBody ?: if (method == "GET" || method == "DELETE") null else "{}".toRequestBody(json))
            try {
                http.newCall(builder.build()).execute().use { res ->
                    val text = res.body?.string().orEmpty()
                    val parsed = try {
                        if (text.isBlank()) JSONObject() else JSONObject(text)
                    } catch (e: JSONException) {
                        throw LiveApiException("bad_response", "The server sent an unexpected response.", res.code)
                    }
                    if (!res.isSuccessful) {
                        val err = parsed.optJSONObject("error")
                        throw LiveApiException(
                            err?.optString("code") ?: "http_${res.code}",
                            err?.optString("message")?.takeIf { it.isNotBlank() } ?: "The server returned an error (${res.code}).",
                            res.code
                        )
                    }
                    parsed.put("__status", res.code)
                }
            } catch (e: IOException) {
                throw LiveApiException("network", "Can't reach OuchLive. Check your internet connection.")
            }
        }

    private fun parseUser(o: JSONObject) = RemoteUser(
        id = o.getString("id"),
        nickname = o.optString("nickname"),
        birthDate = o.optString("birthDate"),
        identity = Identity.fromWire(o.optString("identity")),
        country = o.optString("country"),
        balancePaise = o.optLong("balancePaise")
    )

    suspend fun config(): Result<ServerConfig> = runCatching {
        val o = call("GET", "/v1/config", null)
        val rates = o.optJSONObject("ratesPaisePerMinute") ?: JSONObject()
        val p = o.optJSONObject("payments") ?: JSONObject()
        val packs = p.optJSONArray("packsPaise")
        ServerConfig(
            ratesPaisePerMinute = LiveMode.entries.associateWith { rates.optLong(it.wire) },
            signupCreditPaise = o.optLong("signupCreditPaise"),
            paymentsEnabled = p.optBoolean("enabled"),
            topupPacksPaise = if (packs == null) emptyList() else (0 until packs.length()).map { packs.optLong(it) },
            topupMinPaise = p.optLong("minPaise", 100),
            topupMaxPaise = p.optLong("maxPaise", 5_000_000)
        )
    }

    suspend fun register(nickname: String, birthDate: String, identity: Identity, country: String): Result<Pair<String, RemoteUser>> =
        runCatching {
            val o = call(
                "POST", "/v1/auth/register", null,
                JSONObject().put("nickname", nickname).put("birthDate", birthDate).put("identity", identity.wire).put("country", country)
            )
            o.getString("token") to parseUser(o.getJSONObject("user"))
        }

    suspend fun me(token: String): Result<RemoteUser> = runCatching { parseUser(call("GET", "/v1/me", token).getJSONObject("user")) }

    suspend fun updateMe(token: String, nickname: String? = null, identity: Identity? = null, country: String? = null): Result<RemoteUser> =
        runCatching {
            val body = JSONObject()
            nickname?.let { body.put("nickname", it) }
            identity?.let { body.put("identity", it.wire) }
            country?.let { body.put("country", it) }
            parseUser(call("PATCH", "/v1/me", token, body).getJSONObject("user"))
        }

    suspend fun deleteMe(token: String): Result<Unit> = runCatching { call("DELETE", "/v1/me", token); Unit }

    suspend fun wallet(token: String): Result<WalletData> = runCatching {
        val o = call("GET", "/v1/wallet?limit=50", token)
        val arr = o.optJSONArray("entries")
        val entries = if (arr == null) emptyList() else (0 until arr.length()).map { i ->
            val e = arr.getJSONObject(i)
            LedgerEntry(e.optLong("id"), e.optLong("amountPaise"), e.optString("kind"), e.optString("note"), e.optLong("createdAt"))
        }
        val ords = o.optJSONArray("orders")
        val orders = if (ords == null) emptyList() else (0 until ords.length()).map { i ->
            val e = ords.getJSONObject(i)
            TopUpOrder(e.optString("orderId"), e.optLong("amountPaise"), e.optString("status"), e.optLong("createdAt"), e.optLong("updatedAt"))
        }
        WalletData(o.optLong("balancePaise"), entries, orders)
    }

    /** Uploads a photo or voice note for the current session. Returns its media id. */
    suspend fun uploadMedia(token: String, kind: MessageKind, contentType: String, bytes: ByteArray): Result<String> = runCatching {
        withContext(Dispatchers.IO) {
            if (!configured) throw LiveApiException("not_configured", "Live features aren't set up in this build.")
            val request = Request.Builder()
                .url(baseUrl.trimEnd('/') + "/v1/media?kind=" + kind.wire)
                .header("Authorization", "Bearer $token")
                .post(bytes.toRequestBody(contentType.toMediaType()))
                .build()
            try {
                http.newCall(request).execute().use { res -> parseOrThrow(res).getString("mediaId") }
            } catch (e: IOException) {
                throw LiveApiException("network", "Couldn't send it. Check your internet connection.")
            }
        }
    }

    /** Downloads a photo or voice note shared in the current session. */
    suspend fun downloadMedia(token: String, mediaId: String): Result<ByteArray> = runCatching {
        withContext(Dispatchers.IO) {
            if (!configured) throw LiveApiException("not_configured", "Live features aren't set up in this build.")
            val request = Request.Builder()
                .url(baseUrl.trimEnd('/') + "/v1/media/" + mediaId)
                .header("Authorization", "Bearer $token")
                .build()
            try {
                http.newCall(request).execute().use { res ->
                    if (!res.isSuccessful) parseOrThrow(res)
                    res.body?.bytes() ?: throw LiveApiException("bad_response", "Empty file.")
                }
            } catch (e: IOException) {
                throw LiveApiException("network", "Couldn't load it. Check your internet connection.")
            }
        }
    }

    private fun parseOrThrow(res: Response): JSONObject {
        val text = res.body?.string().orEmpty()
        val parsed = try {
            if (text.isBlank()) JSONObject() else JSONObject(text)
        } catch (e: JSONException) {
            throw LiveApiException("bad_response", "The server sent an unexpected response.", res.code)
        }
        if (!res.isSuccessful) {
            val err = parsed.optJSONObject("error")
            throw LiveApiException(
                err?.optString("code") ?: "http_${res.code}",
                err?.optString("message")?.takeIf { it.isNotBlank() } ?: "The server returned an error (${res.code}).",
                res.code
            )
        }
        return parsed
    }

    suspend fun createOrder(token: String, amountPaise: Long): Result<PaymentOrder> = runCatching {
        val o = call("POST", "/v1/payments/orders", token, JSONObject().put("amountPaise", amountPaise))
        PaymentOrder(o.getString("orderId"), o.optLong("amountPaise"), o.optString("provider"), o.optString("publicKey"))
    }

    /** Asks the server to verify a payment with the gateway. Only a server "credited" means the money arrived. */
    suspend fun confirmPayment(token: String, orderId: String, paymentId: String, signature: String): Result<Pair<PaymentStatus, Long>> =
        runCatching {
            val o = call(
                "POST", "/v1/payments/confirm", token,
                JSONObject().put("orderId", orderId).put("paymentId", paymentId).put("signature", signature)
            )
            val status = if (o.optString("status") == "credited") PaymentStatus.CREDITED else PaymentStatus.PENDING
            status to o.optLong("balancePaise")
        }

    suspend fun orderStatus(token: String, orderId: String): Result<Pair<String, Long>> = runCatching {
        val o = call("GET", "/v1/payments/orders/$orderId", token)
        o.optString("status") to o.optLong("balancePaise")
    }
}
