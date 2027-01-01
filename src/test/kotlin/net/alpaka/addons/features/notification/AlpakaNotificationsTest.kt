package net.alpaka.addons.features.notification

import com.mojang.blaze3d.platform.InputConstants
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.util.concurrent.TimeUnit

class AlpakaNotificationsTest {
    /**
     * A burst of notices with nothing drawing them, which is what the HUD being hidden looks like.
     * A fifth notice while four were up used to loop forever inside enqueue.
     */
    @Test
    @Timeout(value = 5, unit = TimeUnit.SECONDS)
    fun burstWithoutRenderingStaysBounded() {
        repeat(20) { AlpakaNotifications.send("Notice $it", "", 0, 5_000L) }
        assertTrue(AlpakaNotifications.liveCount() <= 4, "more than four notices on screen")
        assertTrue(AlpakaNotifications.keptCount() <= 8, "the list grew without bound")
    }

    /**
     * A notice's button letter is the letter the key types on the player's layout; a key without a
     * Latin letter there counts by its place on a US keyboard, and digits and the like by nothing.
     */
    @Test
    fun buttonLettersFollowTheLayout() {
        assertEquals('y', AlpakaNotifications.keyLetter(InputConstants.KEY_Y, 'y'.code))
        // German QWERTZ: the key in QWERTY's Z place types a y.
        assertEquals('y', AlpakaNotifications.keyLetter(InputConstants.KEY_Z, 'y'.code))
        // Russian: the key types a Cyrillic letter, so its place decides.
        assertEquals('n', AlpakaNotifications.keyLetter(InputConstants.KEY_N, 'т'.code))
        assertEquals(0.toChar(), AlpakaNotifications.keyLetter(InputConstants.KEY_1, '1'.code))
    }
}
