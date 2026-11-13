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
}
