package com.example.live

import org.json.JSONArray
import org.json.JSONObject

/** Messages from the server over the live socket. See server/README.md. */
sealed interface ServerEvent {
    data class Hello(val userId: String, val balancePaise: Long) : ServerEvent
    data class Searching(val phase: String) : ServerEvent
    data class SearchCancelled(val reason: String) : ServerEvent
    data class CodeWaiting(val code: String, val mode: LiveMode) : ServerEvent
    data class Matched(
        val sessionId: String,
        val mode: LiveMode,
        val kind: String,
        val initiator: Boolean,
        val ratePaisePerMinute: Long,
        val peer: Peer,
        val iceServers: List<IceServerConfig>,
        val ratesPaise: Map<LiveMode, Long> = emptyMap()
    ) : ServerEvent
    data class Chat(val message: LiveMessage) : ServerEvent
    /** The partner is typing, recording a voice note, or stopped ("idle"). */
    data class Typing(val activity: String) : ServerEvent
    /** The partner's phone received ("delivered") or showed ("read") these messages. */
    data class Receipt(val status: String, val ids: List<String>) : ServerEvent
    data class Signal(val data: JSONObject) : ServerEvent
    data class Billing(
        val live: Boolean,
        val balancePaise: Long?,
        val secondsLeft: Long?,
        val ratePaisePerMinute: Long? = null,
        val billedMode: LiveMode? = null
    ) : ServerEvent
    data class LowBalance(val secondsLeft: Long) : ServerEvent
    data class SessionEnded(val sessionId: String, val reason: String, val durationMs: Long, val balancePaise: Long) : ServerEvent
    /** I started a call in the chat; it is ringing on the partner's phone. */
    data class CallRinging(val callMode: LiveMode, val ratePaisePerMinute: Long, val iceServers: List<IceServerConfig>) : ServerEvent
    /** The partner is calling me. */
    data class CallIncoming(val callMode: LiveMode, val ratePaisePerMinute: Long, val iceServers: List<IceServerConfig>) : ServerEvent
    data class CallAccepted(val callMode: LiveMode, val initiator: Boolean) : ServerEvent
    /** "active" once both phones have media flowing, "reconnecting" when it drops. */
    data class CallState(val state: String, val callMode: LiveMode) : ServerEvent
    data class CallModeChanged(val callMode: LiveMode, val byMe: Boolean, val ratePaisePerMinute: Long) : ServerEvent
    data class CallEnded(val reason: String, val callMode: LiveMode?) : ServerEvent
    data class Error(val code: String, val message: String) : ServerEvent
}

data class IceServerConfig(val urls: List<String>, val username: String?, val credential: String?)

object Protocol {
    fun parse(raw: String): ServerEvent? {
        val o = try {
            JSONObject(raw)
        } catch (e: Exception) {
            return null
        }
        return when (o.optString("type")) {
            "hello" -> ServerEvent.Hello(o.optString("userId"), o.optLong("balancePaise"))
            "searching" -> ServerEvent.Searching(o.optString("phase", "regional"))
            "search_cancelled" -> ServerEvent.SearchCancelled(o.optString("reason"))
            "code_waiting" -> {
                val mode = LiveMode.fromWire(o.optString("mode")) ?: return null
                ServerEvent.CodeWaiting(o.optString("code"), mode)
            }
            "matched" -> {
                val mode = LiveMode.fromWire(o.optString("mode")) ?: return null
                val p = o.optJSONObject("peer") ?: JSONObject()
                val rates = o.optJSONObject("ratesPaise")
                ServerEvent.Matched(
                    sessionId = o.optString("sessionId"),
                    mode = mode,
                    kind = o.optString("kind", "random"),
                    initiator = o.optBoolean("initiator"),
                    ratePaisePerMinute = o.optLong("ratePaisePerMinute"),
                    peer = Peer(
                        nickname = p.optString("nickname", "Someone"),
                        identity = Identity.fromWire(p.optString("identity")),
                        country = p.optString("country")
                    ),
                    iceServers = parseIceServers(o.optJSONArray("iceServers")),
                    ratesPaise = if (rates == null) emptyMap() else LiveMode.entries.filter { rates.has(it.wire) }.associateWith { rates.optLong(it.wire) }
                )
            }
            "chat" -> ServerEvent.Chat(
                LiveMessage(
                    id = o.optString("id"),
                    fromMe = o.optString("from") == "me",
                    text = o.optString("text"),
                    sentAt = o.optLong("sentAt"),
                    clientId = o.optString("clientId").takeIf { it.isNotEmpty() && it != "null" },
                    kind = MessageKind.fromWire(o.optString("kind")),
                    mediaId = o.optString("mediaId").takeIf { it.isNotEmpty() },
                    durationMs = o.optLong("durationMs"),
                    width = o.optInt("width"),
                    height = o.optInt("height")
                )
            )
            "typing" -> ServerEvent.Typing(o.optString("activity", "typing").ifEmpty { "typing" })
            "receipt" -> {
                val arr = o.optJSONArray("ids") ?: JSONArray()
                ServerEvent.Receipt(o.optString("status"), (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotEmpty() })
            }
            "signal" -> o.optJSONObject("data")?.let { ServerEvent.Signal(it) }
            "billing" -> ServerEvent.Billing(
                live = o.optString("state") == "live",
                balancePaise = if (o.has("balancePaise")) o.optLong("balancePaise") else null,
                secondsLeft = if (o.has("secondsLeft") && !o.isNull("secondsLeft")) o.optLong("secondsLeft") else null,
                ratePaisePerMinute = if (o.has("ratePaisePerMinute")) o.optLong("ratePaisePerMinute") else null,
                billedMode = LiveMode.fromWire(o.optString("billedMode"))
            )
            "low_balance" -> ServerEvent.LowBalance(o.optLong("secondsLeft"))
            "session_ended" -> ServerEvent.SessionEnded(
                sessionId = o.optString("sessionId"),
                reason = o.optString("reason"),
                durationMs = o.optLong("durationMs"),
                balancePaise = o.optLong("balancePaise")
            )
            "call_ringing", "call_incoming" -> {
                val mode = callMode(o) ?: return null
                val rate = o.optLong("ratePaisePerMinute")
                val ice = parseIceServers(o.optJSONArray("iceServers"))
                if (o.optString("type") == "call_ringing") ServerEvent.CallRinging(mode, rate, ice) else ServerEvent.CallIncoming(mode, rate, ice)
            }
            "call_accepted" -> ServerEvent.CallAccepted(callMode(o) ?: return null, o.optBoolean("initiator"))
            "call_state" -> ServerEvent.CallState(o.optString("state"), callMode(o) ?: return null)
            "call_mode" -> ServerEvent.CallModeChanged(callMode(o) ?: return null, o.optString("by") == "me", o.optLong("ratePaisePerMinute"))
            "call_ended" -> ServerEvent.CallEnded(o.optString("reason", "ended"), callMode(o))
            "error" -> ServerEvent.Error(o.optString("code"), o.optString("message", "Something went wrong."))
            else -> null
        }
    }

    private fun callMode(o: JSONObject): LiveMode? = when (o.optString("callMode")) {
        "audio" -> LiveMode.AUDIO
        "video" -> LiveMode.VIDEO
        else -> null
    }

    fun parseIceServers(arr: JSONArray?): List<IceServerConfig> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val s = arr.optJSONObject(i) ?: return@mapNotNull null
            val urls = when (val u = s.opt("urls")) {
                is JSONArray -> (0 until u.length()).map { u.optString(it) }
                is String -> listOf(u)
                else -> emptyList()
            }.filter { it.isNotBlank() }
            if (urls.isEmpty()) null
            else IceServerConfig(urls, s.optString("username").ifEmpty { null }, s.optString("credential").ifEmpty { null })
        }
    }

    // ---- messages to the server ----

    fun search(mode: LiveMode, wants: Set<Identity>): String = JSONObject()
        .put("type", "search")
        .put("mode", mode.wire)
        .put("wants", JSONArray(wants.map { it.wire }))
        .toString()

    fun cancelSearch(): String = JSONObject().put("type", "cancel_search").toString()

    fun createCode(mode: LiveMode): String = JSONObject().put("type", "create_code").put("mode", mode.wire).toString()

    fun joinCode(code: String, mode: LiveMode): String =
        JSONObject().put("type", "join_code").put("code", code).put("mode", mode.wire).toString()

    fun chat(text: String, clientId: String): String =
        JSONObject().put("type", "chat").put("kind", "text").put("text", text).put("clientId", clientId).toString()

    fun chatImage(mediaId: String, width: Int, height: Int, clientId: String): String = JSONObject()
        .put("type", "chat").put("kind", "image").put("mediaId", mediaId)
        .put("width", width).put("height", height).put("clientId", clientId)
        .toString()

    fun chatVoice(mediaId: String, durationMs: Long, clientId: String): String = JSONObject()
        .put("type", "chat").put("kind", "voice").put("mediaId", mediaId)
        .put("durationMs", durationMs).put("clientId", clientId)
        .toString()

    /** [activity] is "typing", "recording" or "idle". */
    fun typing(activity: String = "typing"): String = JSONObject().put("type", "typing").put("activity", activity).toString()

    fun receipt(status: String, ids: List<String>): String =
        JSONObject().put("type", "receipt").put("status", status).put("ids", JSONArray(ids)).toString()

    fun signal(data: JSONObject): String = JSONObject().put("type", "signal").put("data", data).toString()

    fun media(connected: Boolean): String = JSONObject().put("type", "media").put("connected", connected).toString()

    fun callStart(callMode: LiveMode): String = JSONObject().put("type", "call_start").put("callMode", callMode.wire).toString()

    fun callAccept(): String = JSONObject().put("type", "call_accept").toString()

    fun callDecline(): String = JSONObject().put("type", "call_decline").toString()

    fun callEnd(): String = JSONObject().put("type", "call_end").toString()

    fun callSwitch(callMode: LiveMode): String = JSONObject().put("type", "call_switch").put("callMode", callMode.wire).toString()

    fun leave(): String = JSONObject().put("type", "leave").toString()

    fun report(reason: String): String = JSONObject().put("type", "report").put("reason", reason).toString()
}
