package net.alpaka.addons.features.vanguard;

import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The line shapes are Hypixel's, as the game log has them, with the names changed. */
class VanguardCallTest {

    private static final String BOT = "BridgeBot";

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', value = {
            "Guild > Finder [Lime]: vang                   | GUILD | gc inv",
            "Guild > [MVP+] Finder [Helper]: vang          | GUILD | gc inv",
            "Guild > ♲ [MVP+] Finder [Lime]: vang          | GUILD | gc inv",
            "Guild > [MVP++] Finder ቾ [Lime]: Vanguard     | GUILD | gc inv",
            "Guild > [312] [VIP] Finder: VANG              | GUILD | gc inv",
            "Guild > Finder [Lemon]: vang join             | GUILD | gc inv",
            "Guild > Finder [Lemon]: found a VanGuard!!    | GUILD | gc inv",
            "Guild > Finder: VANG!!!                       | GUILD | gc inv",
            "Party > Finder: found a vang                  | PARTY | pc inv",
            "Party > Finder: i got a vanguard              | PARTY | pc inv",
            "Party > [MVP++] Finder: vang                  | PARTY | pc inv",
            "Party > ♲ [MVP+] Finder: Entered a Vanguard mineshaft! | PARTY | pc inv",
    })
    void readsACall(String line, VanguardCall.Channel channel, String answer) {
        VanguardCall call = VanguardCall.parse(line, BOT);
        assertNotNull(call);
        assertEquals("Finder", call.sender());
        assertEquals(channel, call.channel());
        assertEquals(answer, call.channel().askForInvite());
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
            "Party > Finder: vang?",
            "Guild > Finder: vanguard?",
            "Party > Finder: VANG?!",
            "Guild > Finder: how much is a vang worth?",
            "Party > Finder: anyone found a vang yet?",
            "Guild > Finder: i opened a vanguard yesterday",
            "Party > Finder: vang is so expensive",
            "Guild > Finder: when was the last vang?",
            "Party > Finder: found a vang yesterday",
            "Guild > Finder: found a vang?",
            "Guild > BridgeBot [Helper]: vang",
            // Other mods' lines
            "Guild > Finder [Lemon]: [SkyHanni] Profit for Vanguard Corpse: -24.7M",
            "Guild > ♲ [MVP+] Finder [Lemon]: [SkyHanni] Profit for Vanguard Corpse: 31.2M",
            "Party > ♲ [MVP++] Finder: x: -138, y: 4, z: -170 | (Vanguard Corpse)",
            // The bridge bot, relaying Discord or answering a command
            "Guild > [VIP] BridgeBot [Helper]: Someone: vang?",
            "Guild > [VIP] BridgeBot [Helper]: Someone: how much is a vang worth?",
            "Guild > [VIP] BridgeBot [Helper]: Reminder: Star Cult is here",
            "Party > [VIP] BridgeBot: Someone: vang",
            // Somebody who is not the bot, quoting a call
            "Guild > Finder [Lime]: Someone: vang",
            "Guild > BridgeBot [Helper]: Someone has entered 137 shafts and looted: 122 Lapis - 0 Vanguards",
            // Not the word itself
            "Guild > Finder [Lime]: how many vangs?",
            "Guild > Finder [Lime]: evangelion",
            "Guild > Vang [Lime]: hello",
            "Guild > Finder [Vang]: hello",
            // Other channels, and a call quoted in one
            "[MVP+] Finder: vang",
            "Officer > [MVP+] Finder [Lime]: vang",
            "Co-op > [MVP+] Finder: vang",
            "From [MVP+] Finder: vang",
            "[MVP+] Someone: Guild > Finder: vang",
            "Guild > Finder joined.",
    })
    void leavesOtherLinesAlone(String line) {
        assertNull(VanguardCall.parse(line, BOT));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', value = {
            "Guild > [VIP] BridgeBot [Helper]: YouGotHelp: Vang           | YouGotHelp",
            "Guild > ♲ [MVP+] BridgeBot [Helper]: YouGotHelp: found a vang! | YouGotHelp",
            "Guild > BridgeBot: Two Words: vanguard                       | Two Words",
            "Guild > [VIP] BridgeBot [Helper]: VultureAir⇾Someone: vang   | VultureAir",
    })
    void readsACallTheBridgeBotRelays(String line, String author) {
        assertEquals(new VanguardCall(VanguardCall.Channel.GUILD, author), VanguardCall.parse(line, BOT));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', value = {
            "Guild > Guest [Lemon]: inv                     | GUILD | party invite Guest",
            "Guild > ♲ [MVP+] Guest [Lime]: me              | GUILD | party invite Guest",
            "Guild > Guest [Lime]: inmvvvv                  | GUILD | party invite Guest",
            "Guild > Guest [Lemon]: mer                     | GUILD | party invite Guest",
            "Guild > Guest: Invite me pls!                  | GUILD | party invite Guest",
            "Guild > Guest: me?                             | GUILD | party invite Guest",
            "Guild > [VIP] BridgeBot [Helper]: Guest: inv   | GUILD | party invite Guest",
            "Party > [MVP++] Guest: me too                  | PARTY | party warp",
    })
    void readsAnAnswerToACall(String line, VanguardCall.Channel channel, String command) {
        VanguardCall reply = VanguardCall.parseReply(line, BOT);
        assertEquals(new VanguardCall(channel, "Guest"), reply);
        assertEquals(command, VanguardHost.commandFor(reply));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
            "Guild > Guest [Lemon]: vang",
            "Guild > Guest [Lemon]: meow",
            "Guild > Guest [Lemon]: inventory full",
            "Guild > Guest [Lemon]: he invited me",
            "Guild > Guest [Lemon]: not me",
            "Guild > BridgeBot [Helper]: inv",
            // A Discord name no party can invite
            "Guild > [VIP] BridgeBot [Helper]: Two Words: inv",
            "Officer > Guest [Lemon]: inv",
            "From [MVP+] Guest: inv",
    })
    void leavesLinesThatAreNoAnswerAlone(String line) {
        assertNull(VanguardCall.parseReply(line, BOT));
    }

    @Test
    void callsOutWhatItReadsAsACallItself() {
        assertEquals("gc vang", VanguardCall.Channel.GUILD.callOut());
        assertEquals("pc vang", VanguardCall.Channel.PARTY.callOut());
        assertNotNull(VanguardCall.parse("Guild > Finder [Lime]: vang", BOT));
    }

    @Test
    void theHostsNoticesNameTheKeys() {
        assertEquals(List.of("You found a Vang, want to share it?", "[G] Guild   [P] Party   [N] Ignore"),
                VanguardHost.offerLines().stream().map(Component::getString).toList());
        assertEquals(List.of("Guest wants to join, invite them?", "[Y] Invite    [N] Ignore"),
                VanguardHost.replyLines(new VanguardCall(VanguardCall.Channel.GUILD, "Guest")).stream().map(Component::getString).toList());
        assertEquals(List.of("Guest wants to join, warp the party?", "[Y] Warp    [N] Ignore"),
                VanguardHost.replyLines(new VanguardCall(VanguardCall.Channel.PARTY, "Guest")).stream().map(Component::getString).toList());
    }

    @Test
    void knowsAVanguardMineshaftByTheSidebar() {
        assertEquals("m88AP", VanguardCall.vanguardShaft(List.of("SKYBLOCK", "12/28/26 m88AP FAIR_1")));
        assertTrue(VanguardCall.inVanguardShaft(List.of("SKYBLOCK", "12/28/26 m88AP FAIR_1", "Cold: 0❄")));
        assertTrue(VanguardCall.inVanguardShaft(List.of("SKYBLOCK", " 12/28/26  m88AP FAIR_1 ")));
        assertFalse(VanguardCall.inVanguardShaft(List.of("SKYBLOCK", "12/28/26 m88AP LITT_L")));
        assertFalse(VanguardCall.inVanguardShaft(List.of("SKYBLOCK", "12/28/26 m27BD")));
        assertFalse(VanguardCall.inVanguardShaft(List.of()));
    }

    @Test
    void knowsWhenTheSidebarNamesTheServer() {
        assertTrue(VanguardCall.namesServer(List.of("SKYBLOCK", "12/28/26 m27BD")));
        assertTrue(VanguardCall.namesServer(List.of("SKYBLOCK", "12/28/26 m88AP FAIR_1")));
        assertFalse(VanguardCall.namesServer(List.of("SKYBLOCK", "Purse: 3,414,606")));
        assertFalse(VanguardCall.namesServer(List.of()));
    }

    @Test
    void worksWithoutABridgeBot() {
        assertNotNull(VanguardCall.parse("Guild > Finder [Lime]: vang", ""));
        assertNotNull(VanguardCall.parse("Guild > Finder [Lime]: vang", "  "));
        assertNotNull(VanguardCall.parse("Guild > Finder [Lime]: vang", null));
    }

    @Test
    void knowsTheBridgeBotInAnyCaseAndWithSpacesAround() {
        assertNull(VanguardCall.parse("Guild > [VIP] BridgeBot [Helper]: vang", " bridgebot "));
    }

    @Test
    void ignoresNoLineAtAll() {
        assertNull(VanguardCall.parse(null, BOT));
        assertNull(VanguardCall.parse("", BOT));
    }

    @Test
    void theWarningStartsBelowWhateverElseIsUnderTheCrosshair() {
        assertEquals(10, VanguardHelper.belowCrosshair(false, false, 17, 0));
        assertEquals(32, VanguardHelper.belowCrosshair(true, false, 17, 0));
        assertEquals(27, VanguardHelper.belowCrosshair(false, true, 17, 0));
        assertEquals(49, VanguardHelper.belowCrosshair(true, true, 17, 0));
        // A pickaxe ring or bar pushes it down only when nothing above it already did.
        assertEquals(16, VanguardHelper.belowCrosshair(false, false, 17, 14));
        assertEquals(14, VanguardHelper.belowCrosshair(false, false, 17, 11.25f));
        assertEquals(32, VanguardHelper.belowCrosshair(true, false, 17, 14));
    }

    @Test
    void theNoticeNamesTheFinderAndTheKeys() {
        var lines = VanguardHelper.lines(new VanguardCall(VanguardCall.Channel.GUILD, "Finder"), false)
                .stream().map(Component::getString).toList();
        assertEquals(List.of("Finder found a Vang, want to open it?", "[Y] Join    [N] Ignore"), lines);
    }

    @Test
    void missingKeyDoesNotReplaceTheJoinAction() {
        var lines = VanguardHelper.lines(new VanguardCall(VanguardCall.Channel.PARTY, "Finder"), true)
                .stream().map(Component::getString).toList();
        assertEquals(List.of("Finder found a Vang, want to open it?", "No Skeleton Key in inventory!",
                "[Y] Join    [N] Ignore"), lines);
    }
}
