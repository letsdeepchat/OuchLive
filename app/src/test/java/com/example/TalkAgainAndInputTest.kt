package com.example

import com.example.domain.Backoff
import com.example.domain.TapThrottle
import com.example.live.ChatImages
import com.example.live.Identity
import com.example.live.LiveMode
import com.example.live.Protocol
import com.example.live.ServerEvent
import com.example.ui.screens.live.cleanRoomCode
import com.example.ui.screens.live.isValidRoomCode
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TalkAgainAndInputTest {

    @Test
    fun matchedCarriesPeerIdAndOldServersStillParse() {
        val withId = Protocol.parse("""{"type":"matched","sessionId":"s","mode":"chat","peer":{"id":"u42","nickname":"Asha","identity":"beta","country":"IN"}}""") as ServerEvent.Matched
        assertEquals("u42", withId.peer.id)
        val old = Protocol.parse("""{"type":"matched","sessionId":"s","mode":"chat","peer":{"nickname":"Asha"}}""") as ServerEvent.Matched
        assertEquals("", old.peer.id)
    }

    @Test
    fun parsesDirectInviteEvents() {
        val ringing = Protocol.parse("""{"type":"direct_ringing","mode":"video","peer":{"id":"u1","nickname":"Ravi","identity":"alpha","country":"IN"}}""") as ServerEvent.DirectRinging
        assertEquals("u1", ringing.peer.id)
        assertEquals(LiveMode.VIDEO, ringing.mode)
        val incoming = Protocol.parse("""{"type":"direct_incoming","mode":"audio","ratePaisePerMinute":1200,"from":{"id":"u2","nickname":"Mia","identity":"beta","country":"US"}}""") as ServerEvent.DirectIncoming
        assertEquals("Mia", incoming.from.nickname)
        assertEquals(Identity.BETA, incoming.from.identity)
        assertEquals(1200L, incoming.ratePaisePerMinute)
        assertEquals("direct_no_answer", (Protocol.parse("""{"type":"direct_cancelled","reason":"direct_no_answer"}""") as ServerEvent.DirectCancelled).reason)
    }

    @Test
    fun buildsDirectInviteMessages() {
        val invite = JSONObject(Protocol.directInvite("u9", LiveMode.AUDIO))
        assertEquals("direct_invite", invite.getString("type"))
        assertEquals("u9", invite.getString("peerId"))
        assertEquals("audio", invite.getString("mode"))
        assertEquals("direct_accept", JSONObject(Protocol.directAccept()).getString("type"))
        assertEquals("direct_decline", JSONObject(Protocol.directDecline()).getString("type"))
    }

    @Test
    fun roomCodeIsTrimmedCleanedAndValidated() {
        assertEquals("AB12CD", cleanRoomCode("  ab 12-cd \n"))
        assertEquals("ABCDEFGHIJKL", cleanRoomCode("abcdefghijklmnop"))
        assertEquals("ABC", cleanRoomCode("äbc😀ABC").takeLast(3))
        assertFalse(isValidRoomCode(""))
        assertFalse(isValidRoomCode("ABC"))
        assertTrue(isValidRoomCode("ABCD"))
        assertTrue(isValidRoomCode("ABCDEFGHIJKL"))
        assertFalse(isValidRoomCode("ABCDEFGHIJKLM"))
        assertFalse(isValidRoomCode("abcd"))
    }

    @Test
    fun throttleLetsOneTapThroughPerWindow() {
        var now = 0L
        val t = TapThrottle(700) { now }
        assertTrue(t.tryAcquire())
        now = 100; assertFalse(t.tryAcquire())
        now = 300; assertFalse(t.tryAcquire())
        now = 699; assertFalse(t.tryAcquire())
        now = 700; assertTrue(t.tryAcquire())
        // Five quick taps on Join: exactly one gets through.
        var joins = 0
        now = 10_000
        repeat(5) { if (t.tryAcquire()) joins++; now += 50 }
        assertEquals(1, joins)
    }

    @Test
    fun backoffGrowsIsCappedAndJittered() {
        assertEquals(500L, Backoff.delayMs(0) { 0 })
        assertEquals(1_000L, Backoff.delayMs(0) { it - 1 })
        assertEquals(4_000L, Backoff.delayMs(3) { 0 })
        assertEquals(7_500L, Backoff.delayMs(20) { 0 })
        assertTrue(Backoff.delayMs(20) { it - 1 } <= 15_000L)
    }

    @Test
    fun largePhotosAreSubsampledBeforeDecoding() {
        assertEquals(1, ChatImages.sampleSize(1280, 720))
        assertEquals(2, ChatImages.sampleSize(4000, 3000))
        assertEquals(4, ChatImages.sampleSize(8160, 6120))
        // An ultra-tall screenshot keeps its long side at or above the target before the exact scale.
        assertEquals(2, ChatImages.sampleSize(1080, 2600))
    }
}
