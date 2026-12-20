package com.example.e2e

import com.example.live.Identity
import com.example.live.LiveApi
import com.example.live.LiveMode
import com.example.live.LiveSocket
import com.example.live.MessageKind
import com.example.live.Protocol
import com.example.live.ServerEvent
import com.example.live.SocketState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * The app's own networking code (LiveApi + LiveSocket + Protocol) against a real OuchLive server.
 *
 * Runs when E2E_SERVER_URL points at a server (CI starts one from server/ before the unit tests);
 * otherwise it is skipped. Two (or three) "phones" register, get matched, and talk.
 */
class ClientServerE2ETest {
    private val base = System.getenv("E2E_SERVER_URL").orEmpty().trimEnd('/')
    private val http = OkHttpClient.Builder().readTimeout(15, TimeUnit.SECONDS).build()
    private val api = LiveApi(base, http, allowCleartextForTests = true)
    private lateinit var scope: CoroutineScope
    private val phones = mutableListOf<Phone>()

    @Before
    fun setUp() {
        assumeTrue("Set E2E_SERVER_URL to run the client-server end-to-end tests", base.isNotEmpty())
        scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    }

    @After
    fun tearDown() {
        if (!::scope.isInitialized) return
        phones.forEach { it.socket.stop() }
        scope.cancel()
    }

    /** One app install: an account, a live socket, and everything the server has sent it. */
    inner class Phone(val nickname: String, val token: String, val userId: String) {
        val socket = LiveSocket(base, http, scope)
        val inbox = Channel<ServerEvent>(Channel.UNLIMITED)

        suspend fun connect() {
            scope.launch { socket.events.collect { if (System.getenv("E2E_DEBUG") != null) println("[$nickname] <- $it"); inbox.send(it) } }
            socket.start(token)
            withTimeout(10_000) { socket.state.first { it == SocketState.CONNECTED } }
        }

        fun send(text: String) = assertTrue("$nickname couldn't send $text", socket.send(text))

        /** Events that arrived but nobody has waited for yet, in order. */
        val unread = ArrayDeque<ServerEvent>()

        /**
         * Waits for the next event of type [T] (matching [where]). Other events stay queued for later
         * waits, so the test doesn't depend on the order of, say, "billing" and "call_state".
         */
        suspend inline fun <reified T : ServerEvent> next(timeoutMs: Long = 8_000, crossinline where: (T) -> Boolean = { true }): T {
            unread.firstOrNull { it is T && where(it) }?.let { found ->
                unread.remove(found)
                return found as T
            }
            return withTimeout(timeoutMs) {
                var found: T? = null
                while (found == null) {
                    val e = inbox.receive()
                    if (e is ServerEvent.Error) println("[$nickname] server error: ${e.code} ${e.message}")
                    if (e is T && where(e)) found = e else unread.addLast(e)
                }
                found
            }
        }

        suspend fun balance(): Long = api.wallet(token).getOrThrow().balancePaise
    }

    private suspend fun phone(nickname: String, identity: Identity, country: String = "IN"): Phone {
        val (token, user) = api.register(nickname, "01/01/1995", identity, country).getOrThrow()
        return Phone(nickname, token, user.id).also {
            phones += it
            it.connect()
        }
    }

    private suspend fun randomPair(mode: LiveMode, a: Phone, b: Phone): Pair<ServerEvent.Matched, ServerEvent.Matched> {
        a.send(Protocol.search(mode, Identity.entries.toSet()))
        b.send(Protocol.search(mode, Identity.entries.toSet()))
        val ma = a.next<ServerEvent.Matched>()
        val mb = b.next<ServerEvent.Matched>()
        assertEquals(ma.sessionId, mb.sessionId)
        return ma to mb
    }

    private fun offer(n: Int) = JSONObject().put("kind", "offer").put("sdp", "v=0 fake-offer-$n")

    @Test
    fun configHasRatesAndSmallTopUpMinimum() = runBlocking {
        val config = api.config().getOrThrow()
        assertTrue(config.ratesPaisePerMinute.keys.containsAll(LiveMode.entries))
        assertTrue("Top-ups from ₹1 must be allowed, got ${config.topupMinPaise}", config.topupMinPaise <= 100)
    }

    @Test
    fun peopleWhoMetByCodeCanStillMeetRandomly() = runBlocking {
        // The reported bug: after a room-code session, two testers could never be paired by random search.
        val a = phone("Asha ${tag()}", Identity.BETA)
        val b = phone("Ravi ${tag()}", Identity.ALPHA)
        a.send(Protocol.createCode(LiveMode.CHAT))
        val code = a.next<ServerEvent.CodeWaiting>().code
        b.send(Protocol.joinCode(code, LiveMode.CHAT))
        assertEquals("code", a.next<ServerEvent.Matched>().kind)
        b.next<ServerEvent.Matched>()
        a.send(Protocol.leave())
        a.next<ServerEvent.SessionEnded>()
        b.next<ServerEvent.SessionEnded>()

        val (ma, mb) = randomPair(LiveMode.CHAT, a, b)
        assertEquals("random", ma.kind)
        assertEquals(b.nickname, ma.peer.nickname)
        assertEquals(a.nickname, mb.peer.nickname)
        assertNotEquals("exactly one side makes the WebRTC offer", ma.initiator, mb.initiator)
        a.send(Protocol.leave())
    }

    @Test
    fun chatBothWaysWithTypingAndTicks() = runBlocking {
        val a = phone("Meera ${tag()}", Identity.BETA)
        val b = phone("Kabir ${tag()}", Identity.ALPHA)
        randomPair(LiveMode.CHAT, a, b)
        b.next<ServerEvent.Billing> { it.live }

        a.send(Protocol.typing("typing"))
        assertEquals("typing", b.next<ServerEvent.Typing>().activity)

        a.send(Protocol.chat("hello 👋", "c-1"))
        val echo = a.next<ServerEvent.Chat>()
        assertTrue(echo.message.fromMe)
        assertEquals("c-1", echo.message.clientId)
        val got = b.next<ServerEvent.Chat>()
        assertFalse(got.message.fromMe)
        assertEquals("hello 👋", got.message.text)
        assertEquals(echo.message.id, got.message.id)

        b.send(Protocol.receipt("delivered", listOf(got.message.id)))
        assertEquals(listOf(got.message.id), a.next<ServerEvent.Receipt> { it.status == "delivered" }.ids)
        b.send(Protocol.receipt("read", listOf(got.message.id)))
        a.next<ServerEvent.Receipt> { it.status == "read" }

        b.send(Protocol.chat("hi!", "c-2"))
        assertEquals("hi!", a.next<ServerEvent.Chat> { !it.message.fromMe }.message.text)
        a.send(Protocol.leave())
        assertEquals("you_left", a.next<ServerEvent.SessionEnded>().reason)
        assertEquals("peer_left", b.next<ServerEvent.SessionEnded>().reason)
    }

    @Test
    fun randomAudioCallSignalsBillsOnlyWhenConnectedAndEndsForBoth() = runBlocking {
        val a = phone("Isha ${tag()}", Identity.LAMBDA)
        val b = phone("Dev ${tag()}", Identity.ALPHA)
        val before = a.balance()
        val (ma, mb) = randomPair(LiveMode.AUDIO, a, b)
        val (caller, callee) = if (ma.initiator) a to b else b to a
        assertTrue(ma.iceServers.isNotEmpty())

        // Offer, answer and ICE candidates pass through untouched, in both directions.
        caller.send(Protocol.signal(offer(1)))
        assertEquals("v=0 fake-offer-1", callee.next<ServerEvent.Signal>().data.getString("sdp"))
        callee.send(Protocol.signal(JSONObject().put("kind", "answer").put("sdp", "v=0 fake-answer")))
        assertEquals("answer", caller.next<ServerEvent.Signal>().data.getString("kind"))
        callee.send(Protocol.signal(JSONObject().put("kind", "ice").put("candidate", "candidate:1 1 udp 1 10.0.0.1 5000 typ host").put("sdpMid", "0").put("sdpMLineIndex", 0)))
        assertEquals("ice", caller.next<ServerEvent.Signal>().data.getString("kind"))

        // Not billed until both phones report media flowing.
        caller.send(Protocol.media(true))
        delay(300)
        assertEquals(before, a.balance())
        callee.send(Protocol.media(true))
        assertEquals("active", a.next<ServerEvent.CallState>().state)
        assertTrue(a.next<ServerEvent.Billing> { it.live }.live)

        a.send(Protocol.callEnd())
        assertEquals("you_left", a.next<ServerEvent.SessionEnded>().reason)
        assertEquals("peer_left", b.next<ServerEvent.SessionEnded>().reason)
        delay(200)
        assertTrue("the audio minute was charged", a.balance() < before)
        assertTrue(mb.ratePaisePerMinute > 0)
    }

    @Test
    fun videoCallFromChatRingsAcceptsSwitchesAndReturnsToChat() = runBlocking {
        val a = phone("Zoya ${tag()}", Identity.BETA)
        val b = phone("Arun ${tag()}", Identity.ALPHA)
        randomPair(LiveMode.CHAT, a, b)
        a.next<ServerEvent.Billing> { it.live && it.billedMode == LiveMode.CHAT }

        a.send(Protocol.callStart(LiveMode.VIDEO))
        assertEquals(LiveMode.VIDEO, a.next<ServerEvent.CallRinging>().callMode)
        val incoming = b.next<ServerEvent.CallIncoming>()
        assertEquals(LiveMode.VIDEO, incoming.callMode)
        assertTrue(incoming.iceServers.isNotEmpty())

        b.send(Protocol.callAccept())
        assertTrue("the caller makes the offer", a.next<ServerEvent.CallAccepted>().initiator)
        assertFalse(b.next<ServerEvent.CallAccepted>().initiator)
        a.send(Protocol.signal(offer(2)))
        b.next<ServerEvent.Signal>()

        a.send(Protocol.media(true))
        b.send(Protocol.media(true))
        assertEquals("active", a.next<ServerEvent.CallState>().state)
        val videoBilling = a.next<ServerEvent.Billing> { it.live && it.billedMode == LiveMode.VIDEO }
        val videoRate = videoBilling.ratePaisePerMinute ?: 0

        // Camera off: it becomes an audio call at the audio rate.
        b.send(Protocol.callSwitch(LiveMode.AUDIO))
        val switched = a.next<ServerEvent.CallModeChanged>()
        assertEquals(LiveMode.AUDIO, switched.callMode)
        assertFalse(switched.byMe)
        assertTrue(b.next<ServerEvent.CallModeChanged>().byMe)
        val audioBilling = a.next<ServerEvent.Billing> { it.live && it.billedMode == LiveMode.AUDIO }
        assertTrue((audioBilling.ratePaisePerMinute ?: 0) < videoRate)

        // Hang up: back to the chat (and the chat rate), session still open.
        b.send(Protocol.callEnd())
        assertEquals("peer_ended", a.next<ServerEvent.CallEnded>().reason)
        assertEquals("ended", b.next<ServerEvent.CallEnded>().reason)
        a.next<ServerEvent.Billing> { it.live && it.billedMode == LiveMode.CHAT }
        a.send(Protocol.chat("still here?", "c-9"))
        assertEquals("still here?", b.next<ServerEvent.Chat>().message.text)
        a.send(Protocol.leave())
    }

    @Test
    fun declinedAndUnansweredCallsEndCleanlyAndStayOnTheChatRate() = runBlocking {
        val a = phone("Neha ${tag()}", Identity.BETA)
        val b = phone("Om ${tag()}", Identity.ALPHA)
        randomPair(LiveMode.CHAT, a, b)
        a.next<ServerEvent.Billing> { it.live && it.billedMode == LiveMode.CHAT }
        a.send(Protocol.callStart(LiveMode.AUDIO))
        b.next<ServerEvent.CallIncoming>()
        b.send(Protocol.callDecline())
        assertEquals("peer_declined", a.next<ServerEvent.CallEnded>().reason)
        assertEquals("declined", b.next<ServerEvent.CallEnded>().reason)

        // Nobody answers: the server gives up after RING_TIMEOUT_MS (CI runs it with 5 s).
        a.send(Protocol.callStart(LiveMode.VIDEO))
        b.next<ServerEvent.CallIncoming>()
        assertEquals("no_answer", a.next<ServerEvent.CallEnded>(timeoutMs = 40_000).reason)
        assertTrue("ringing never switched billing to a call rate",
            a.unread.filterIsInstance<ServerEvent.Billing>().none { it.billedMode != null && it.billedMode != LiveMode.CHAT })
        a.send(Protocol.leave())
    }

    @Test
    fun photosAndVoiceNotesReachOnlyThePartner() = runBlocking {
        val a = phone("Tara ${tag()}", Identity.BETA)
        val b = phone("Yash ${tag()}", Identity.ALPHA)
        val outsider = phone("Eve ${tag()}", Identity.LAMBDA)
        a.send(Protocol.createCode(LiveMode.CHAT))
        val code = a.next<ServerEvent.CodeWaiting>().code
        b.send(Protocol.joinCode(code, LiveMode.CHAT))
        a.next<ServerEvent.Matched>()
        b.next<ServerEvent.Matched>()

        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) + ByteArray(200) { it.toByte() }
        val imageId = api.uploadMedia(a.token, MessageKind.IMAGE, "image/jpeg", jpeg).getOrThrow()
        a.send(Protocol.chatImage(imageId, 640, 480, "img-1"))
        val photo = b.next<ServerEvent.Chat>().message
        assertEquals(MessageKind.IMAGE, photo.kind)
        assertEquals(imageId, photo.mediaId)
        assertEquals(640, photo.width)
        assertArrayEquals(jpeg, api.downloadMedia(b.token, imageId).getOrThrow())
        assertTrue("someone outside the session can't fetch it", api.downloadMedia(outsider.token, imageId).isFailure)

        // An .m4a starts with an "ftyp" box.
        val m4a = byteArrayOf(0, 0, 0, 0x18) + "ftypM4A ".toByteArray() + ByteArray(300)
        val voiceId = api.uploadMedia(b.token, MessageKind.VOICE, "audio/mp4", m4a).getOrThrow()
        b.send(Protocol.chatVoice(voiceId, 4_200, "v-1"))
        val note = a.next<ServerEvent.Chat> { !it.message.fromMe }.message
        assertEquals(MessageKind.VOICE, note.kind)
        assertEquals(4_200L, note.durationMs)
        assertArrayEquals(m4a, api.downloadMedia(a.token, voiceId).getOrThrow())

        // Not a picture: refused.
        assertTrue(api.uploadMedia(a.token, MessageKind.IMAGE, "image/jpeg", "not an image".toByteArray()).isFailure)
        a.send(Protocol.leave())
    }

    @Test
    fun roomCodeVideoSessionHasTheSameCallFeatures() = runBlocking {
        val a = phone("Lina ${tag()}", Identity.BETA)
        val b = phone("Sam ${tag()}", Identity.ALPHA)
        a.send(Protocol.createCode(LiveMode.VIDEO))
        val code = a.next<ServerEvent.CodeWaiting>().code
        b.send(Protocol.joinCode(code, LiveMode.VIDEO))
        val ma = a.next<ServerEvent.Matched>()
        val mb = b.next<ServerEvent.Matched>()
        assertEquals(LiveMode.VIDEO, ma.mode)
        assertNotEquals(ma.initiator, mb.initiator)
        a.send(Protocol.media(true))
        b.send(Protocol.media(true))
        a.next<ServerEvent.CallState> { it.state == "active" }
        // Chat works during a call too.
        b.send(Protocol.chat("can you hear me?", "c-1"))
        assertEquals("can you hear me?", a.next<ServerEvent.Chat>().message.text)
        b.send(Protocol.callEnd())
        assertEquals("peer_left", a.next<ServerEvent.SessionEnded>().reason)
    }

    @Test
    fun walletShowsSessionDebitsAndRejectsBadTopUps() = runBlocking {
        val a = phone("Riya ${tag()}", Identity.BETA)
        val b = phone("Jay ${tag()}", Identity.ALPHA)
        randomPair(LiveMode.CHAT, a, b)
        a.next<ServerEvent.Billing> { it.live }
        a.send(Protocol.leave())
        a.next<ServerEvent.SessionEnded>()
        delay(200)
        val w = api.wallet(a.token).getOrThrow()
        assertTrue("a credit and a debit at least", w.entries.any { it.amountPaise > 0 } && w.entries.any { it.amountPaise < 0 })
        // ₹0.50 is below every gateway's minimum.
        assertTrue(api.createOrder(a.token, 50).isFailure)
    }

    private fun tag() = UUID.randomUUID().toString().take(4)

    @Test
    fun recentCallTalkAgainAndPerPersonCameraState() = runBlocking {
        val a = phone("Tara ${tag()}", Identity.BETA)
        val b = phone("Arjun ${tag()}", Identity.ALPHA)
        a.send(Protocol.createCode(LiveMode.CHAT))
        val code = a.next<ServerEvent.CodeWaiting>().code
        b.send(Protocol.joinCode(code, LiveMode.CHAT))
        val first = a.next<ServerEvent.Matched>()
        b.next<ServerEvent.Matched>()
        // The id saved to Recent Calls is the partner's real server id.
        assertEquals(b.userId, first.peer.id)
        a.send(Protocol.leave())
        a.next<ServerEvent.SessionEnded>()
        b.next<ServerEvent.SessionEnded>()

        // Tapping the Recent Calls row -> Video: rings b, b accepts, a direct video session starts.
        a.send(Protocol.directInvite(first.peer.id, LiveMode.VIDEO))
        assertEquals(b.userId, a.next<ServerEvent.DirectRinging>().peer.id)
        val incoming = b.next<ServerEvent.DirectIncoming>()
        assertEquals(a.userId, incoming.from.id)
        assertEquals(LiveMode.VIDEO, incoming.mode)
        b.send(Protocol.directAccept())
        val ma = a.next<ServerEvent.Matched>()
        val mb = b.next<ServerEvent.Matched>()
        assertEquals("direct", ma.kind)
        assertEquals(LiveMode.VIDEO, ma.mode)

        // a turns their camera off: b receives it stamped as a's, for this session only.
        a.send(Protocol.signal(Protocol.mediaState(com.example.live.ParticipantMedia(videoEnabled = false))))
        val sig = b.next<ServerEvent.Signal> { it.data.optString("kind") == "media_state" }
        val theirs = Protocol.parseMediaState(sig.data, expectedSender = mb.peer.id, sessionId = mb.sessionId, myId = b.userId)
        assertEquals(false, theirs?.videoEnabled)
        // The same payload is rejected if treated as coming from anyone else.
        assertEquals(null, Protocol.parseMediaState(sig.data, expectedSender = "someone-else", sessionId = mb.sessionId, myId = b.userId))
        a.send(Protocol.leave())
        a.next<ServerEvent.SessionEnded>()
        b.next<ServerEvent.SessionEnded>()
        Unit
    }
}
