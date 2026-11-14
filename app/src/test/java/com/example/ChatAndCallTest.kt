package com.example

import com.example.live.ChatImages
import com.example.live.Delivery
import com.example.live.LedgerEntry
import com.example.live.LiveMessage
import com.example.live.LiveMode
import com.example.live.MediaState
import com.example.live.MessageKind
import com.example.live.Peer
import com.example.live.TopUpOrder
import com.example.live.callEndReasonText
import com.example.ui.screens.live.callStatusText
import com.example.ui.screens.live.peerStatusText
import com.example.ui.screens.walletHistory
import com.example.ui.viewmodel.CallPhase
import com.example.ui.viewmodel.CallUi
import com.example.ui.viewmodel.LiveState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatAndCallTest {
    private val session = LiveState.InSession(
        sessionId = "s", mode = LiveMode.CHAT, kind = "random",
        peer = Peer("Asha", null, "IN"), ratePaisePerMinute = 100, matchedAt = 0
    )

    @Test fun photosAreScaledToAtMost1280KeepingShape() {
        assertEquals(1280 to 960, ChatImages.scaledSize(4000, 3000))
        assertEquals(720 to 1280, ChatImages.scaledSize(1080, 1920))
        assertEquals(800 to 600, ChatImages.scaledSize(800, 600))
        assertEquals(1280 to 1, ChatImages.scaledSize(20000, 10))
        assertEquals(0 to 0, ChatImages.scaledSize(0, 100))
    }

    @Test fun headerStatusFollowsWhatThePartnerIsDoing() {
        val now = 100_000L
        assertEquals("Online", peerStatusText(session, now))
        assertEquals("typing…", peerStatusText(session.copy(peerActivity = "typing", peerActivityAt = now - 1000), now))
        assertEquals("recording audio…", peerStatusText(session.copy(peerActivity = "recording", peerActivityAt = now - 1000), now))
        // A stale "typing" (no update for 6 s) fades back to Online.
        assertEquals("Online", peerStatusText(session.copy(peerActivity = "typing", peerActivityAt = now - 7000), now))
        assertEquals("In call", peerStatusText(session.copy(call = CallUi(LiveMode.VIDEO, CallPhase.ACTIVE, connectedAt = 1)), now))
        assertEquals("Calling…", peerStatusText(session.copy(call = CallUi(LiveMode.AUDIO, CallPhase.OUTGOING)), now))
    }

    @Test fun callScreenStatus() {
        assertEquals("Incoming video call", callStatusText(CallUi(LiveMode.VIDEO, CallPhase.INCOMING), null, 0))
        assertEquals("Ringing…", callStatusText(CallUi(LiveMode.AUDIO, CallPhase.OUTGOING), null, 0))
        assertEquals("Connecting… not charged yet", callStatusText(CallUi(LiveMode.AUDIO, CallPhase.CONNECTING), MediaState.CONNECTING, 0))
        assertEquals("01:05", callStatusText(CallUi(LiveMode.AUDIO, CallPhase.ACTIVE, connectedAt = 1), MediaState.CONNECTED, 65))
        assertEquals("Reconnecting… billing paused", callStatusText(CallUi(LiveMode.AUDIO, CallPhase.ACTIVE), MediaState.RECONNECTING, 65))
    }

    @Test fun callEndReasonsReadNaturally() {
        assertEquals("Your partner declined the call", callEndReasonText("peer_declined"))
        assertEquals("No answer", callEndReasonText("no_answer"))
        assertEquals("Call ended", callEndReasonText("something_new"))
    }

    @Test fun myMessagesStartAsSendingAndOnlyPendingThen() {
        val mine = LiveMessage("c1", fromMe = true, text = "hi", sentAt = 1, clientId = "c1", delivery = Delivery.SENDING)
        assertTrue(mine.pending)
        assertFalse(mine.copy(delivery = Delivery.READ).pending)
        assertEquals(Delivery.DELIVERED, LiveMessage("m", fromMe = false, text = "", sentAt = 1).delivery)
        assertEquals(MessageKind.TEXT, MessageKind.fromWire("sticker"))
        assertEquals(MessageKind.VOICE, MessageKind.fromWire("voice"))
    }

    @Test fun walletHistoryMergesLedgerAndUnfinishedTopUps() {
        val entries = listOf(
            LedgerEntry(1, 10_000, "signup_credit", "", 100),
            LedgerEntry(2, -300, "call", "Video call with Asha", 300),
            LedgerEntry(3, 50_000, "topup", "Top-up", 500)
        )
        val orders = listOf(
            TopUpOrder("o-paid", 50_000, "paid", 490, 500),
            TopUpOrder("o-failed", 20_000, "failed", 600, 610),
            TopUpOrder("o-open", 1_000, "created", 700, 0)
        )
        val h = walletHistory(entries, orders)
        assertEquals(listOf("oo-open", "oo-failed", "l3", "l2", "l1"), h.map { it.key })
        assertEquals("Not completed", h[0].status)
        assertEquals("Failed", h[1].status)
        assertEquals("Welcome credit", h.last().title)
        assertEquals(null, h.first { it.key == "l2" }.status)
    }
}
