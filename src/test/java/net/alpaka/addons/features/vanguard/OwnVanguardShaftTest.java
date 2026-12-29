package net.alpaka.addons.features.vanguard;

import net.alpaka.addons.features.vanguard.OwnVanguardShaft.Step;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OwnVanguardShaftTest {

    private static final List<String> TUNNELS = List.of("SKYBLOCK", "12/28/26 m27BD", "Cold: 0❄");
    private static final List<String> VANGUARD = List.of("SKYBLOCK", "12/28/26 m202E FAIR_1", "Cold: -1❄");
    private static final List<String> OTHER_VANGUARD = List.of("SKYBLOCK", "12/28/26 m88AP FAIR_1");
    private static final List<String> TOPAZ = List.of("SKYBLOCK", "12/28/26 m31C TOPA_1");
    private static final List<String> LOADING = List.of("SKYBLOCK");

    private static final String PORTAL = "WOW! You found a Glacite Mineshaft portal!";
    private static final String SUMMONED = "Party Leader, [MVP+] Loading_Cxde, summoned you to their server.";

    private final OwnVanguardShaft shaft = new OwnVanguardShaft();

    private void chat(String line, long at) {
        shaft.onChat(line, "Alpakaa", at);
    }

    @Test
    void aMineshaftWalkedIntoIsFoundOnce() {
        chat(PORTAL, 1_000);
        assertEquals(Step.NONE, shaft.onSidebar(TUNNELS, 2_000));
        assertEquals(Step.NONE, shaft.onSidebar(LOADING, 8_000));
        assertEquals(Step.FOUND, shaft.onSidebar(VANGUARD, 9_000));
        assertTrue(shaft.inside());
        assertEquals(Step.NONE, shaft.onSidebar(VANGUARD, 9_250));
    }

    @Test
    void worksWithoutThePortalLine() {
        assertEquals(Step.FOUND, shaft.onSidebar(VANGUARD, 9_000));
    }

    @Test
    void aWarpIntoSomebodyElsesIsNotAFind() {
        chat(SUMMONED, 1_000);
        chat("⛏ Kinderdorf entered the mineshaft!", 3_000);
        chat("⛏ Alpakaa entered the mineshaft!", 3_000);
        assertEquals(Step.NONE, shaft.onSidebar(VANGUARD, 4_000));
        assertFalse(shaft.inside());
        // Nor later on, once the warp is long ago.
        assertEquals(Step.NONE, shaft.onSidebar(VANGUARD, 90_000));
        assertFalse(shaft.inside());
    }

    @Test
    void aWarpAfterFindingAPortalIsStillAWarp() {
        chat(PORTAL, 1_000);
        chat(SUMMONED, 20_000);
        assertEquals(Step.NONE, shaft.onSidebar(VANGUARD, 24_000));
    }

    @Test
    void followingSomebodyThroughTheirPortalIsNotAFind() {
        chat("⛏ Kinderdorf entered the mineshaft!", 1_000);
        assertEquals(Step.NONE, shaft.onSidebar(VANGUARD, 4_000));
    }

    @Test
    void theOwnPortalCountsEvenWhenAFriendGoesInFirst() {
        chat(PORTAL, 1_000);
        chat("⛏ Kinderdorf entered the mineshaft!", 5_000);
        assertEquals(Step.FOUND, shaft.onSidebar(VANGUARD, 8_000));
    }

    @Test
    void theOwnEntryLineIsNobodyElse() {
        chat("⛏ Alpakaa entered the mineshaft!", 3_000);
        assertEquals(Step.FOUND, shaft.onSidebar(VANGUARD, 4_000));
    }

    @Test
    void chatQuotingTheLinesChangesNothing() {
        chat("Guild > [MVP+] Someone [Lemon]: " + SUMMONED, 1_000);
        chat("Party > Someone: Kinderdorf entered the mineshaft!", 1_000);
        assertEquals(Step.FOUND, shaft.onSidebar(VANGUARD, 4_000));
    }

    @Test
    void leavingAndComingBackIsNotANewFind() {
        shaft.onSidebar(VANGUARD, 1_000);
        assertEquals(Step.NONE, shaft.onSidebar(LOADING, 2_000));
        assertTrue(shaft.inside());
        assertEquals(Step.LEFT, shaft.onSidebar(TUNNELS, 3_000));
        assertFalse(shaft.inside());
        assertEquals(Step.NONE, shaft.onSidebar(VANGUARD, 4_000));
        assertTrue(shaft.inside());
        assertEquals(Step.FOUND, shaft.onSidebar(OTHER_VANGUARD, 90_000));
    }

    @Test
    void warpedFromTheOwnIntoAnotherLeavesTheOwn() {
        shaft.onSidebar(VANGUARD, 1_000);
        chat(SUMMONED, 50_000);
        assertEquals(Step.LEFT, shaft.onSidebar(OTHER_VANGUARD, 53_000));
        assertFalse(shaft.inside());
    }

    @Test
    void otherMineshaftsAreNoVanguard() {
        chat(PORTAL, 1_000);
        assertEquals(Step.NONE, shaft.onSidebar(TOPAZ, 4_000));
        assertFalse(shaft.inside());
    }
}
