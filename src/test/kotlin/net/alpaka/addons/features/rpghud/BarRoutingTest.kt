package net.alpaka.addons.features.rpghud

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class BarRoutingTest {

    private val raw = Any()

    /** A server packet's events, run inside the packet handler's mark. */
    private fun BarRouting.fromServer(events: BarRouting.() -> Unit) {
        serverPacket(true)
        events()
        serverPacket(false)
    }

    @Test
    fun anUntouchedActionBarIsReadOnceAndKnownAgainAtTheOverlay() {
        val routing = BarRouting()
        routing.fromServer {
            assertTrue(allow(raw))
            assertFalse(game(raw, "bar"), "already read at the first stage")
        }
        assertTrue(routing.isActionBar(raw, "bar"))
    }

    @Test
    fun aRewrittenActionBarIsReadUnmodifiedAndItsLeftoversAreNoNotice() {
        // Skyblocker's status bars: health and mana cut out at MODIFY_GAME, a new component handed on.
        val routing = BarRouting()
        val rewritten = Any()
        routing.fromServer {
            assertTrue(allow(raw))
            assertFalse(game(rewritten, "5/7 Secrets"))
        }
        assertTrue(routing.isActionBar(rewritten, "5/7 Secrets"))
        assertTrue(routing.isActionBar(Any(), "5/7 Secrets"), "a copy with the same text is still the action bar")
        assertFalse(routing.isActionBar(Any(), "Press Shift to dismount"))
    }

    @Test
    fun aMessageCancelledAfterThisModsTurnIsNotReadTwice() {
        val routing = BarRouting()
        routing.fromServer {
            assertTrue(allow(raw))
            assertFalse(canceled(raw))
        }
    }

    @Test
    fun aMessageCancelledBeforeThisModsTurnIsReadFromTheCancellation() {
        // Skyblocker cancels an action bar it has emptied; ALLOW_GAME then never reaches this mod.
        val routing = BarRouting()
        routing.fromServer { assertTrue(canceled(raw)) }
        // And the next one, cancelled the same way, as well.
        val next = Any()
        routing.fromServer { assertTrue(canceled(next)) }
    }

    @Test
    fun aClientSideOverlayMessageIsNotTheActionBar() {
        val routing = BarRouting()
        routing.fromServer {
            allow(raw)
            game(raw, "bar")
        }
        // Another mod's player.sendOverlayMessage: the same events, outside any server packet.
        val notice = Any()
        assertFalse(routing.allow(notice))
        assertFalse(routing.game(notice, "Chest Value: 1.2M"))
        assertFalse(routing.canceled(notice))
        assertFalse(routing.isActionBar(notice, "Chest Value: 1.2M"), "it is shown as a notice")
        assertTrue(routing.isActionBar(raw, "bar"), "and does not make the action bar forget itself")
    }

    @Test
    fun withoutThePacketHookEveryMessageCountsAsTheServers() {
        val routing = BarRouting()
        assertTrue(routing.allow(raw))
        assertFalse(routing.game(raw, "bar"))
        assertTrue(routing.isActionBar(raw, "bar"))
    }

    @Test
    fun aNewWorldForgetsWhatWasHandedOver() {
        val routing = BarRouting()
        routing.fromServer {
            allow(raw)
            game(raw, "bar")
        }
        routing.reset()
        assertFalse(routing.isActionBar(raw, "bar"))
    }
}
