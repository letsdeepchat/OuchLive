package com.example

import com.example.live.Countries
import com.example.live.Identity
import com.example.live.LiveMode
import com.example.live.Money
import com.example.live.Protocol
import com.example.live.ServerEvent
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveProtocolTest {

    @Test
    fun parsesMatchWithPeerAndIceServers() {
        val e = Protocol.parse(
            """{"type":"matched","sessionId":"s1","mode":"video","kind":"random","initiator":true,"ratePaisePerMinute":400,
               "peer":{"nickname":"Asha","identity":"beta","country":"IN"},
               "iceServers":[{"urls":["stun:stun.example:3478"]},{"urls":"turn:turn.example:3478","username":"u","credential":"p"}]}"""
        ) as ServerEvent.Matched
        assertEquals("s1", e.sessionId)
        assertEquals(LiveMode.VIDEO, e.mode)
        assertTrue(e.initiator)
        assertEquals(400L, e.ratePaisePerMinute)
        assertEquals("Asha", e.peer.nickname)
        assertEquals(Identity.BETA, e.peer.identity)
        assertEquals(2, e.iceServers.size)
        assertEquals(listOf("turn:turn.example:3478"), e.iceServers[1].urls)
        assertEquals("u", e.iceServers[1].username)
        assertNull(e.iceServers[0].username)
    }

    @Test
    fun parsesChatEchoAndPeerMessages() {
        val mine = Protocol.parse("""{"type":"chat","from":"me","clientId":"c1","id":"m1","text":"hi","sentAt":5}""") as ServerEvent.Chat
        assertTrue(mine.message.fromMe)
        assertEquals("c1", mine.message.clientId)
        val theirs = Protocol.parse("""{"type":"chat","from":"peer","id":"m2","text":"hey","sentAt":6}""") as ServerEvent.Chat
        assertFalse(theirs.message.fromMe)
        assertNull(theirs.message.clientId)
    }

    @Test
    fun parsesBillingAndEnd() {
        val live = Protocol.parse("""{"type":"billing","state":"live","balancePaise":999,"secondsLeft":42}""") as ServerEvent.Billing
        assertTrue(live.live)
        assertEquals(999L, live.balancePaise)
        assertEquals(42L, live.secondsLeft)
        val paused = Protocol.parse("""{"type":"billing","state":"paused"}""") as ServerEvent.Billing
        assertFalse(paused.live)
        assertNull(paused.balancePaise)
        val end = Protocol.parse("""{"type":"session_ended","sessionId":"s","reason":"insufficient_balance","durationMs":61000,"balancePaise":0}""")
            as ServerEvent.SessionEnded
        assertEquals("insufficient_balance", end.reason)
        assertEquals(61000L, end.durationMs)
    }

    @Test
    fun ignoresUnknownOrBrokenMessages() {
        assertNull(Protocol.parse("not json"))
        assertNull(Protocol.parse("""{"type":"something_new"}"""))
        assertNull(Protocol.parse("""{"type":"matched","mode":"hologram"}"""))
    }

    @Test
    fun buildsSearchWithFilters() {
        val o = JSONObject(Protocol.search(LiveMode.AUDIO, setOf(Identity.ALPHA, Identity.LAMBDA)))
        assertEquals("search", o.getString("type"))
        assertEquals("audio", o.getString("mode"))
        val wants = o.getJSONArray("wants")
        assertEquals(setOf("alpha", "lambda"), (0 until wants.length()).map { wants.getString(it) }.toSet())
    }

    @Test
    fun formatsRupees() {
        assertEquals("₹10,000", Money.format(1_000_000))
        assertEquals("₹1.50", Money.format(150))
        assertEquals("₹2/min", Money.perMinute(200))
    }

    @Test
    fun countryHelpers() {
        assertEquals("India", Countries.name("IN"))
        assertEquals("🇮🇳", Countries.flag("IN"))
        assertEquals("IN", Countries.guess("in", null))
        assertEquals("BR", Countries.guess("", "br"))
    }

    @Test
    fun parsesCallEventsReceiptsAndTyping() {
        val ring = Protocol.parse("""{"type":"call_incoming","callMode":"video","ratePaisePerMinute":400,"iceServers":[{"urls":"stun:s"}]}""") as ServerEvent.CallIncoming
        assertEquals(LiveMode.VIDEO, ring.callMode)
        assertEquals(400L, ring.ratePaisePerMinute)
        assertEquals(1, ring.iceServers.size)
        assertTrue(Protocol.parse("""{"type":"call_ringing","callMode":"audio","ratePaisePerMinute":200}""") is ServerEvent.CallRinging)
        assertTrue((Protocol.parse("""{"type":"call_accepted","callMode":"audio","initiator":true}""") as ServerEvent.CallAccepted).initiator)
        assertEquals("active", (Protocol.parse("""{"type":"call_state","state":"active","callMode":"audio"}""") as ServerEvent.CallState).state)
        val mode = Protocol.parse("""{"type":"call_mode","callMode":"audio","by":"peer","ratePaisePerMinute":200}""") as ServerEvent.CallModeChanged
        assertFalse(mode.byMe)
        assertEquals(LiveMode.AUDIO, mode.callMode)
        assertEquals("no_answer", (Protocol.parse("""{"type":"call_ended","reason":"no_answer","callMode":"video"}""") as ServerEvent.CallEnded).reason)
        assertNull(Protocol.parse("""{"type":"call_incoming","callMode":"chat"}"""))

        val r = Protocol.parse("""{"type":"receipt","status":"read","ids":["m1","m2",""]}""") as ServerEvent.Receipt
        assertEquals(listOf("m1", "m2"), r.ids)
        assertEquals("recording", (Protocol.parse("""{"type":"typing","activity":"recording"}""") as ServerEvent.Typing).activity)
        assertEquals("typing", (Protocol.parse("""{"type":"typing"}""") as ServerEvent.Typing).activity)

        val billing = Protocol.parse("""{"type":"billing","state":"live","ratePaisePerMinute":400,"billedMode":"video"}""") as ServerEvent.Billing
        assertEquals(LiveMode.VIDEO, billing.billedMode)
        assertEquals(400L, billing.ratePaisePerMinute)
    }

    @Test
    fun parsesPhotoAndVoiceMessages() {
        val photo = Protocol.parse("""{"type":"chat","from":"peer","id":"m1","kind":"image","mediaId":"x","width":640,"height":480,"text":"","sentAt":1}""") as ServerEvent.Chat
        assertEquals(com.example.live.MessageKind.IMAGE, photo.message.kind)
        assertEquals("x", photo.message.mediaId)
        assertEquals(640, photo.message.width)
        val voice = Protocol.parse("""{"type":"chat","from":"me","id":"m2","clientId":"c","kind":"voice","mediaId":"y","durationMs":4200,"sentAt":1}""") as ServerEvent.Chat
        assertEquals(com.example.live.MessageKind.VOICE, voice.message.kind)
        assertEquals(4200L, voice.message.durationMs)
        val m = Protocol.parse("""{"type":"matched","sessionId":"s","mode":"chat","ratesPaise":{"chat":100,"audio":200,"video":400},"peer":{}}""") as ServerEvent.Matched
        assertEquals(400L, m.ratesPaise[LiveMode.VIDEO])
    }

    @Test
    fun buildsCallAndMediaMessages() {
        assertEquals("video", JSONObject(Protocol.callStart(LiveMode.VIDEO)).getString("callMode"))
        assertEquals("call_accept", JSONObject(Protocol.callAccept()).getString("type"))
        assertEquals("call_decline", JSONObject(Protocol.callDecline()).getString("type"))
        assertEquals("call_end", JSONObject(Protocol.callEnd()).getString("type"))
        assertEquals("audio", JSONObject(Protocol.callSwitch(LiveMode.AUDIO)).getString("callMode"))
        val img = JSONObject(Protocol.chatImage("id1", 10, 20, "c1"))
        assertEquals("image", img.getString("kind"))
        assertEquals(20, img.getInt("height"))
        val v = JSONObject(Protocol.chatVoice("id2", 3000, "c2"))
        assertEquals("voice", v.getString("kind"))
        assertEquals(3000L, v.getLong("durationMs"))
        assertEquals("text", JSONObject(Protocol.chat("hi", "c3")).getString("kind"))
        val rc = JSONObject(Protocol.receipt("delivered", listOf("a", "b")))
        assertEquals(2, rc.getJSONArray("ids").length())
        assertEquals("recording", JSONObject(Protocol.typing("recording")).getString("activity"))
    }
}
