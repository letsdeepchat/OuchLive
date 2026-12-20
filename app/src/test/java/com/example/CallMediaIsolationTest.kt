package com.example

import com.example.live.CallMedia
import com.example.live.CallMediaEvent
import com.example.live.CallParticipants
import com.example.live.Facing
import com.example.live.ParticipantMedia
import com.example.live.Protocol
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Proves that one person's camera/mic events never change the other person's state. */
class CallMediaIsolationTest {
    private val start = CallParticipants.start(video = true)

    @Test
    fun remoteCameraFlipNeverTouchesMyCameraOrMirroring() {
        val before = start.copy(local = start.local.copy(facing = Facing.FRONT))
        val after = CallMedia.reduce(before, CallMediaEvent.Remote(ParticipantMedia(videoEnabled = true, facing = Facing.REAR)))
        assertEquals(before.local, after.local)
        assertTrue(after.local.videoEnabled)
        assertTrue("my front preview stays mirrored", CallMedia.mirrorLocal(after.local.facing))
        assertEquals(Facing.REAR, after.remote.facing)
        assertFalse("partner's video is never mirrored on my phone", CallMedia.MIRROR_REMOTE)
    }

    @Test
    fun myCameraOffNeverTouchesPartnersVideo() {
        val after = CallMedia.reduce(start, CallMediaEvent.LocalCamera(false))
        assertFalse(after.local.videoEnabled)
        assertTrue("my audio keeps flowing", after.local.audioEnabled)
        assertEquals(start.remote, after.remote)
        assertTrue(after.remote.videoEnabled)
    }

    @Test
    fun partnersCameraOffNeverTouchesMine() {
        val after = CallMedia.reduce(start, CallMediaEvent.Remote(ParticipantMedia(videoEnabled = false)))
        assertFalse(after.remote.videoEnabled)
        assertEquals(start.local, after.local)
    }

    @Test
    fun myFlipChangesOnlyMyFacingAndMirroring() {
        val rear = CallMedia.reduce(start, CallMediaEvent.LocalFacing(Facing.REAR))
        assertEquals(Facing.REAR, rear.local.facing)
        assertFalse("rear camera isn't mirrored", CallMedia.mirrorLocal(rear.local.facing))
        assertEquals(start.remote, rear.remote)
        val front = CallMedia.reduce(rear, CallMediaEvent.LocalFacing(Facing.FRONT))
        assertTrue(CallMedia.mirrorLocal(front.local.facing))
        assertEquals(start.remote, front.remote)
    }

    @Test
    fun muteIsPerPerson() {
        val iMuted = CallMedia.reduce(start, CallMediaEvent.LocalMic(false))
        assertFalse(iMuted.local.audioEnabled)
        assertTrue(iMuted.remote.audioEnabled)
        val theyMuted = CallMedia.reduce(start, CallMediaEvent.Remote(ParticipantMedia(videoEnabled = true, audioEnabled = false)))
        assertTrue(theyMuted.local.audioEnabled)
        assertFalse(theyMuted.remote.audioEnabled)
    }

    @Test
    fun rapidTogglesEndInTheLastRequestedStateAndNeverLeak() {
        var s = start
        repeat(5) { i -> s = CallMedia.reduce(s, CallMediaEvent.LocalCamera(i % 2 == 1)) }
        assertFalse(s.local.videoEnabled) // off, on, off, on, off
        repeat(5) { i -> s = CallMedia.reduce(s, CallMediaEvent.LocalFacing(if (i % 2 == 0) Facing.REAR else Facing.FRONT)) }
        assertEquals(Facing.REAR, s.local.facing)
        assertEquals(start.remote, s.remote)
    }

    @Test
    fun audioCallUpgradeByPartnerShowsTheirVideoOnly() {
        val audio = CallParticipants.start(video = false)
        val after = CallMedia.reduce(audio, CallMediaEvent.RemoteStartedVideo)
        assertTrue(after.remote.videoEnabled)
        assertFalse("my camera doesn't switch on for me", after.local.videoEnabled)
    }

    // ---- signalling payloads -------------------------------------------------

    @Test
    fun mediaStatePayloadCarriesOnlyMyState() {
        val json = Protocol.mediaState(ParticipantMedia(videoEnabled = false, audioEnabled = true, facing = Facing.REAR))
        assertEquals("media_state", json.getString("kind"))
        assertFalse(json.getBoolean("video"))
        assertTrue(json.getBoolean("audio"))
        assertEquals("rear", json.getString("facing"))
        assertFalse("sender is stamped by the server, never trusted from the client", json.has("senderId"))
    }

    private fun stamped(sender: String, session: String, video: Boolean = false) = JSONObject()
        .put("kind", "media_state").put("senderId", sender).put("sessionId", session)
        .put("video", video).put("audio", true).put("facing", "front")

    @Test
    fun receiverAppliesOnlyThePartnersStateFromThisSession() {
        assertNotNull(Protocol.parseMediaState(stamped("peer", "s1"), expectedSender = "peer", sessionId = "s1", myId = "me"))
        assertNull("someone else", Protocol.parseMediaState(stamped("other", "s1"), "peer", "s1", "me"))
        assertNull("an echo of my own event", Protocol.parseMediaState(stamped("me", "s1"), "peer", "s1", "me"))
        assertNull("an old session", Protocol.parseMediaState(stamped("peer", "s0"), "peer", "s1", "me"))
        assertNull("not media_state", Protocol.parseMediaState(JSONObject().put("kind", "offer"), "peer", "s1", "me"))
        assertNull("missing fields", Protocol.parseMediaState(JSONObject().put("kind", "media_state"), "peer", "s1", "me"))
    }
}
