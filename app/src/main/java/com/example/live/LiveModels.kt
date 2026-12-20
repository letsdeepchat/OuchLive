package com.example.live

import java.text.NumberFormat
import java.util.Locale

/** Who a person is, for matching filters. The labels are the ones shown in the app. */
enum class Identity(val wire: String, val label: String, val meaning: String) {
    ALPHA("alpha", "Alpha", "Men"),
    BETA("beta", "Beta", "Women"),
    LAMBDA("lambda", "Lambda", "LGBTQ+");

    companion object {
        fun fromWire(value: String?): Identity? = entries.firstOrNull { it.wire == value }
    }
}

enum class LiveMode(val wire: String, val label: String) {
    CHAT("chat", "Random Chat"),
    AUDIO("audio", "Random Audio Call"),
    VIDEO("video", "Random Video Call");

    val needsMicrophone get() = this != CHAT
    val needsCamera get() = this == VIDEO

    companion object {
        fun fromWire(value: String?): LiveMode? = entries.firstOrNull { it.wire == value }
    }
}

/** The other person. [id] is their stable server id ("" from servers that predate it). */
data class Peer(val nickname: String, val identity: Identity?, val country: String, val id: String = "")

/** Which way a phone's camera faces. Front is mirrored in its own preview; rear isn't. */
enum class Facing(val wire: String) {
    FRONT("front"), REAR("rear");

    companion object {
        fun fromWire(value: String?): Facing = if (value == "rear") REAR else FRONT
    }
}

/**
 * One participant's own camera and microphone, as that participant reported it. The app keeps one
 * of these for me and one for my partner; nothing ever copies one into the other.
 */
data class ParticipantMedia(
    val videoEnabled: Boolean,
    val audioEnabled: Boolean = true,
    val facing: Facing = Facing.FRONT
)

enum class MessageKind(val wire: String) {
    TEXT("text"),
    IMAGE("image"),
    VOICE("voice");

    companion object {
        fun fromWire(value: String?): MessageKind = entries.firstOrNull { it.wire == value } ?: TEXT
    }
}

/** The ticks on my own messages: sending (clock), sent (one tick), delivered (two), read (two, violet). */
enum class Delivery { SENDING, SENT, DELIVERED, READ, FAILED }

data class LiveMessage(
    val id: String,
    val fromMe: Boolean,
    val text: String,
    val sentAt: Long,
    val clientId: String? = null,
    val kind: MessageKind = MessageKind.TEXT,
    /** Server id of a shared photo or voice note. */
    val mediaId: String? = null,
    val durationMs: Long = 0,
    val width: Int = 0,
    val height: Int = 0,
    /** My own photo or voice note on this phone, shown while it uploads. */
    val localPath: String? = null,
    /** A line from the app itself ("Missed call", "Video call ended"), shown centred. */
    val system: Boolean = false,
    val delivery: Delivery = if (fromMe) Delivery.SENT else Delivery.DELIVERED
) {
    /** Shown greyed out until the server echoes it back. */
    val pending: Boolean get() = delivery == Delivery.SENDING
}

object Money {
    private val inr: NumberFormat = NumberFormat.getCurrencyInstance(Locale("en", "IN"))

    /** 123456 paise -> "₹1,234.56"; whole rupees drop the decimals. */
    fun format(paise: Long): String {
        val rupees = paise / 100.0
        inr.maximumFractionDigits = if (paise % 100 == 0L) 0 else 2
        inr.minimumFractionDigits = if (paise % 100 == 0L) 0 else 2
        return inr.format(rupees)
    }

    fun perMinute(paise: Long) = "${format(paise)}/min"
}

object Countries {
    data class Country(val code: String, val name: String) {
        val flag: String
            get() = code.uppercase().map { Character.toChars(0x1F1E6 + (it - 'A')) }.joinToString("") { String(it) }
    }

    val all: List<Country> by lazy {
        Locale.getISOCountries()
            .map { Country(it, Locale("", it).getDisplayCountry(Locale.ENGLISH)) }
            .sortedBy { it.name }
    }

    fun name(code: String): String = all.firstOrNull { it.code == code }?.name ?: code

    fun flag(code: String): String = if (code.length == 2 && code.all { it in 'A'..'Z' }) Country(code, "").flag else ""

    /** Best guess for the device's country: SIM/network first, then the locale. */
    fun guess(networkCountryIso: String?, simCountryIso: String?): String {
        val candidates = listOf(networkCountryIso, simCountryIso, Locale.getDefault().country)
        return candidates.firstNotNullOfOrNull { c -> c?.uppercase()?.takeIf { code -> all.any { it.code == code } } } ?: "IN"
    }
}

/** Why a call inside a chat stopped, in words a person understands. */
fun callEndReasonText(reason: String): String = when (reason) {
    "ended" -> "Call ended"
    "peer_ended" -> "Your partner ended the call"
    "declined" -> "Call declined"
    "peer_declined" -> "Your partner declined the call"
    "no_answer" -> "No answer"
    "connect_failed" -> "The call couldn't connect"
    "connection_lost" -> "The call was disconnected"
    "insufficient_balance" -> "Not enough balance for the call"
    "peer_insufficient_balance" -> "Your partner's balance ran out"
    else -> "Call ended"
}

/** Why a session ended, in words a person understands. */
fun endReasonText(reason: String): String = when (reason) {
    "you_left" -> "You ended the session."
    "peer_left" -> "Your partner ended the session."
    "peer_disconnected" -> "Your partner lost their connection."
    "you_disconnected" -> "You were disconnected."
    "insufficient_balance" -> "Your wallet balance ran out."
    "peer_insufficient_balance" -> "Your partner's balance ran out."
    "connect_failed" -> "The call couldn't connect. Check your network and try again."
    "connection_lost" -> "The connection was lost."
    "reported" -> "You reported this person. You won't be matched with them again."
    "server_shutdown" -> "The service restarted. Please try again."
    "direct_declined" -> "They declined your invite."
    "direct_no_answer" -> "No answer. They may be away from their phone."
    "direct_unavailable" -> "They're not available right now."
    else -> "The session ended."
}
