package net.alpaka.addons.features.dungeonrun;

import net.alpaka.addons.features.dungeonrun.RunChat.Hit;
import net.alpaka.addons.features.dungeonrun.RunChat.Type;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The run's chat lines, as the game log has them: the maintainer's F3 and F5 runs (November 2026),
 * leading spaces, formatting codes and a chat mod's "(x2)" included. The F7 boss lines that never
 * came up in those runs are the ones in SkyHanni's DungeonBossApi regex tests. Other players' names
 * are made up; the wording is Hypixel's.
 */
class RunChatTest {

    private static Hit parse(String line, String floor) {
        return RunChat.parse(line, floor);
    }

    private static Type type(String line, String floor) {
        Hit hit = parse(line, floor);
        return hit == null ? null : hit.type();
    }

    @Test
    void countdownOnlyItsLastSecond() {
        assertEquals(Type.COUNTDOWN_END, type("Starting in 1 second.", "F5"));
        assertNull(type("Starting in 2 seconds.", "F5"));
        assertNull(type("Starting in 3 seconds.", "F5"));
    }

    @Test
    void mortsFirstLine() {
        assertEquals(Type.MORT_START, type("[NPC] Mort: Here, I found this map when I first entered the dungeon.", "F7"));
    }

    @Test
    void bloodRoom() {
        assertEquals(Type.BLOOD_OPEN, type("The BLOOD DOOR has been opened!", "F5"));
        assertEquals(Type.WATCHER_DONE, type("[BOSS] The Watcher: That will be enough for now.", "F5"));
        assertEquals(Type.BLOOD_CLEAR, type("[BOSS] The Watcher: You have proven yourself. You may pass.", "F3"));
        // The Watcher's other lines are no split, nor the boss.
        assertNull(type("[BOSS] The Watcher: I'm starting to get tired of seeing you around here...", "F5"));
        assertNull(type("[BOSS] The Watcher: Go, fight! (x2)", "F5"));
    }

    @Test
    void quotedInPartyChatNeverCounts() {
        assertNull(type("§9Party §8> §b[MVP§a+§b] Orrin_Vale§f: The BLOOD DOOR has been opened!", "F5"));
        assertNull(type("Party > [MVP+] Orrin_Vale: [BOSS] The Watcher: You have proven yourself. You may pass.", "F5"));
        assertNull(type("Party > [VIP] Kestrel_7: ☠ Defeated Livid in 03m 10s", "F5"));
        assertNull(type("Party > [VIP] Kestrel_7: The Core entrance is opening!", "F7"));
    }

    @Test
    void deathsWithTheirCause() {
        Hit you = parse(" ☠ You were killed by Skeletor and became a ghost.", "F5");
        assertEquals(Type.DEATH, you.type());
        assertEquals("You", you.player());
        assertEquals("Killed by Skeletor", you.detail());

        Hit other = parse(" ☠ Kestrel_7 was killed by Crypt Dreadlord and became a ghost.", "F5");
        assertEquals("Kestrel_7", other.player());
        assertEquals("Killed by Crypt Dreadlord", other.detail());

        Hit mob = parse(" ☠ Marrow_Fen died to a mob and became a ghost.", "F3");
        assertEquals("Marrow_Fen", mob.player());
        assertEquals("Died to a mob", mob.detail());
    }

    @Test
    void aChatModsRepeatCountIsDropped() {
        Hit repeated = parse(" ☠ Kestrel_7 was killed by Crypt Dreadlord and became a ghost. (x2)", "F5");
        assertEquals(Type.DEATH, repeated.type());
        assertEquals("Killed by Crypt Dreadlord", repeated.detail());
        assertEquals("[BOSS] The Watcher: Hmmm... this one!", RunChat.clean("[BOSS] The Watcher: Hmmm... this one! (x3)"));
    }

    @Test
    void revives() {
        Hit byTeammate = parse(" ❣ Alpakaa was revived by Orrin_Vale!", "F5");
        assertEquals(Type.REVIVE, byTeammate.type());
        assertEquals("Alpakaa", byTeammate.player());
        assertEquals("Revived by Orrin_Vale", byTeammate.detail());
        assertEquals("Revived by The Watcher", parse(" ❣ Kestrel_7 was revived by The Watcher!", "F5").detail());
        assertEquals("Revived by Ussaea the Fairy", parse(" ❣ Thistle42 was revived by Ussaea the Fairy!", "F3").detail());
        assertEquals("Revived by Kestrel_7", parse(" ❣ Kestrel_7 was revived by Kestrel_7!", "F5").detail());
        // The line while reviving is not the revive.
        assertNull(parse(" ❣ You are reviving Thistle42!", "F3"));
    }

    @Test
    void puzzles() {
        Hit quiz = parse("[STATUE] Oruo the Omniscient: Quillon answered the final question correctly!", "F5");
        assertEquals(Type.PUZZLE_SOLVED, quiz.type());
        assertEquals("Quillon", quiz.player());
        assertEquals("Quiz", quiz.detail());
        assertNull(parse("[STATUE] Oruo the Omniscient: Quillon answered Question #1 correctly!", "F5"));

        Hit wrongQuiz = parse("[STATUE] Oruo the Omniscient: Alpaka05 chose the wrong answer! I shall never forget this moment of misrememberance.", "F5");
        assertEquals(Type.PUZZLE_FAILED, wrongQuiz.type());
        assertEquals("Alpaka05", wrongQuiz.player());
        // Oruo's "Yikes" names nobody; the line after it does.
        assertNull(parse("[STATUE] Oruo the Omniscient: Yikes", "F5"));

        Hit blaze = parse("PUZZLE FAIL! Orrin_Vale killed a Blaze in the wrong order! Yikes!", "F5");
        assertEquals(Type.PUZZLE_FAILED, blaze.type());
        assertEquals("Orrin_Vale", blaze.player());
        assertEquals("Higher Or Lower", blaze.detail());

        Hit weirdos = parse("PUZZLE SOLVED! Alpaka05 wasn't fooled by Rose! Good job!", "F5");
        assertEquals(Type.PUZZLE_SOLVED, weirdos.type());
        assertEquals("Three Weirdos", weirdos.detail());
        assertEquals("Tic Tac Toe", parse("PUZZLE SOLVED! [MVP+] Alpaka tied Tic Tac Toe! Good job!", "F5").detail());
        assertEquals("Alpaka", parse("PUZZLE SOLVED! [MVP+] Alpaka tied Tic Tac Toe! Good job!", "F5").player());
    }

    @Test
    void theFloorsOwnBossOpensTheBossRoom() {
        Hit livid = parse("[BOSS] Livid: Welcome, you've arrived right on time. I am Livid, the Master of Shadows.", "F5");
        assertEquals(Type.BOSS_LINE, livid.type());
        assertTrue(livid.bossLine());
        // Livid's copies speak with a color word in front of her name.
        assertEquals(Type.BOSS_LINE, type("[BOSS] Smile Livid: Impossible! How did you figure out which one I was?!", "F5"));
        assertNull(type("[BOSS] Doctor Enderman: Wrong one!", "F5"));
        assertEquals(Type.BOSS_LINE, type("[BOSS] The Professor: I was burdened with terrible news recently...", "F3"));
        assertEquals(Type.BOSS_LINE, type("[BOSS] Maxor: WELL! WELL! WELL! LOOK WHO'S HERE!", "M7"));
        // Another floor's boss is no boss here: Necron speaks at the end of every F3.
        assertNull(type("[BOSS] Necron: That is enough, fool!", "F3"));
        assertNull(type("[BOSS] Livid: Welcome, you've arrived right on time. I am Livid, the Master of Shadows.", "F3"));
        assertNull(type("[BOSS] The Professor: I was burdened with terrible news recently...", "E"));
    }

    @Test
    void bossPhasesPerFloor() {
        Hit guardians = parse("[BOSS] The Professor: Oh? You found my Guardians' one weakness?", "F3");
        assertEquals(Type.BOSS_PHASE, guardians.type());
        assertEquals("Guardians Down", guardians.detail());
        assertTrue(guardians.bossLine());
        assertEquals("Professor Down", parse("[BOSS] The Professor: I see. You have forced me to use my ultimate technique.", "M3").detail());
        assertEquals("First Life Down", parse("[BOSS] Bonzo: Oh I'm dead!", "F1").detail());
        assertEquals("Minions Down", parse("[BOSS] Scarf: Did you forget? I was taught by the best! Let's dance.", "F2").detail());
        assertEquals("Terracottas Down", parse("§c[BOSS] Sadan§r§f: ENOUGH!", "F6").detail());
        assertEquals("Giants Down", parse("§c[BOSS] Sadan§r§f: You did it. I understand now, you have earned my respect.", "M6").detail());

        assertEquals("Maxor Down", parse("§4[BOSS] Storm§r§c: §r§cPathetic Maxor, just like expected.", "F7").detail());
        Hit storm = parse("§4[BOSS] Goldor§r§c: §r§cWho dares trespass into my domain?", "F7");
        assertEquals("Storm Down", storm.detail());
        // Goldor is not F7's first boss, so his line marks no boss room of its own.
        assertFalse(storm.bossLine());
        assertEquals("Goldor Down", parse("§4[BOSS] Necron§r§c: §r§cYou went further than any human before, congratulations.", "F7").detail());
        assertEquals("Necron Down", parse("§4[BOSS] Necron§r§c: §r§cAll this, for nothing...", "M7").detail());
        // On F7 Necron's last line is the end of the run, not a phase.
        assertNull(parse("§4[BOSS] Necron§r§c: §r§cAll this, for nothing...", "F7"));
        // A phase line of another floor counts for nothing.
        assertNull(parse("[BOSS] Bonzo: Oh I'm dead!", "F5"));
    }

    @Test
    void floorSevenTerminalsAndTheCore() {
        Hit terminal = parse("§bSprocket_§r§a activated a terminal! (§r§c4§r§a/7)", "F7");
        assertEquals(Type.TERMINAL, terminal.type());
        assertEquals("Sprocket_", terminal.player());
        assertEquals("Terminal", terminal.detail());
        assertEquals(4, terminal.number());
        assertEquals(7, terminal.total());
        Hit device = parse("§bSprocket_§r§a completed a device! (§r§c3§r§a/8)", "M7");
        assertEquals("Device", device.detail());
        assertEquals(8, device.total());
        assertEquals("Lever", parse("§bSprocket_§r§a activated a lever! (§r§c7§r§a/7)", "F7").detail());

        Hit core = parse("§aThe Core entrance is opening!", "F7");
        assertEquals(Type.BOSS_PHASE, core.type());
        assertEquals(RunChat.TERMINALS_DONE, core.detail());
        // Only on floor 7.
        assertNull(parse("§bSprocket_§r§a activated a terminal! (§r§c4§r§a/7)", "F5"));
        assertNull(parse("§aThe Core entrance is opening!", "F6"));
    }

    @Test
    void theEndScreen() {
        assertEquals(Type.END_HEADER, type("                         The Catacombs - Floor V", "F5"));
        assertEquals(Type.END_HEADER, type("                        The Catacombs - Floor III", "F3"));
        assertEquals(Type.END_HEADER, type("Master Mode The Catacombs - Floor VII", "M7"));
        assertEquals(Type.END_HEADER, type("The Catacombs - Entrance", "E"));
        // The line when a player enters is not the end.
        assertNull(type("[MVP+] Thistle42 entered The Catacombs, Floor III!", "F3"));

        Hit record = parse("                Team Score: 302 (S+) (NEW RECORD!)", "F5");
        assertEquals(Type.SCORE, record.type());
        assertEquals(302, record.number());
        assertEquals("S+", record.detail());
        Hit plain = parse("                            Team Score: 296 (S)", "F5");
        assertEquals(296, plain.number());
        assertEquals("S", plain.detail());

        Hit defeated = parse("            ☠ Defeated Livid in 03m 10s (NEW RECORD!)", "F5");
        assertEquals(Type.DEFEATED, defeated.type());
        assertEquals(190, defeated.number());
        assertEquals("Livid", defeated.detail());
        Hit professor = parse("                ☠ Defeated The Professor in 06m 03s", "F3");
        assertEquals(363, professor.number());
        assertEquals("The Professor", professor.detail());
        // Over an hour, and under a minute, in the same format.
        assertEquals(3_725, parse("☠ Defeated Sadan in 1h 02m 05s", "F6").number());
        assertEquals(45, parse("☠ Defeated Bonzo in 45s", "F1").number());

        assertEquals(Type.EXTRA_STATS, type("§f                             §6> §e§lEXTRA STATS §6<", "F5"));
    }

    @Test
    void unrelatedLines() {
        assertNull(parse("", "F5"));
        assertNull(parse(null, "F5"));
        assertNull(parse("Kestrel_7 opened a WITHER door!", "F5"));
        assertNull(parse("[MVP+] Orrin_Vale has obtained Blood Key!", "F5"));
        assertNull(parse("§3Odin §8»§r §b301 §ascore reached in §602m 28s §8|| §eF5§8.", "F5"));
        assertNull(parse("Berserk Milestone ❷: You have dealt 1,750,000 Total Damage so far! 01m 54s", "F5"));
        assertNull(parse("ESSENCE! Orrin_Vale found x10 Ice Essence! (x2)", "F5"));
    }

    @Test
    void causes() {
        assertEquals("Killed by Livid", RunChat.cause("was killed by Livid"));
        assertEquals("Fell to their death with help from Lost Adventurer", RunChat.cause("fell to your death with help from Lost Adventurer"));
        assertEquals("Disconnected", RunChat.cause("disconnected from the Dungeon"));
    }
}
