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
        val iceServers: List<IceServerConfig>
    ) : ServerEvent
    data class Chat(val message: LiveMessage) : ServerEvent
    data object Typing : ServerEvent
    data class Signal(val data: JSONObject) : ServerEvent
    data class Billing(val live: Boolean, val balancePaise: Long?, val secondsLeft: Long?) : ServerEvent
    data class LowBalance(val secondsLeft: Long) : ServerEvent
    data class SessionEnded(val sessionId: String, val reason: String, val durationMs: Long, val balancePaise: Long) : ServerEvent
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
                    iceServers = parseIceServers(o.optJSONArray("iceServers"))
                )
            }
            "chat" -> ServerEvent.Chat(
                LiveMessage(
                    id = o.optString("id"),
                    fromMe = o.optString("from") == "me",
                    text = o.optString("text"),
                    sentAt = o.optLong("sentAt"),
                    clientId = o.optString("clientId").takeIf { it.isNotEmpty() && it != "null" }
                )
            )
            "typing" -> ServerEvent.Typing
            "signal" -> o.optJSONObject("data")?.let { ServerEvent.Signal(it) }
            "billing" -> ServerEvent.Billing(
                live = o.optString("state") == "live",
                balancePaise = if (o.has("balancePaise")) o.optLong("balancePaise") else null,
                secondsLeft = if (o.has("secondsLeft") && !o.isNull("secondsLeft")) o.optLong("secondsLeft") else null
            )
            "low_balance" -> ServerEvent.LowBalance(o.optLong("secondsLeft"))
            "session_ended" -> ServerEvent.SessionEnded(
                sessionId = o.optString("sessionId"),
                reason = o.optString("reason"),
                durationMs = o.optLong("durationMs"),
                balancePaise = o.optLong("balancePaise")
            )
            "error" -> ServerEvent.Error(o.optString("code"), o.optString("message", "Something went wrong."))
            else -> null
        }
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
        JSONObject().put("type", "chat").put("text", text).put("clientId", clientId).toString()

    fun typing(): String = JSONObject().put("type", "typing").toString()

    fun signal(data: JSONObject): String = JSONObject().put("type", "signal").put("data", data).toString()

    fun media(connected: Boolean): String = JSONObject().put("type", "media").put("connected", connected).toString()

    fun leave(): String = JSONObject().put("type", "leave").toString()

    fun report(reason: String): String = JSONObject().put("type", "report").put("reason", reason).toString()
}
