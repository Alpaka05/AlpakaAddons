package net.alpaka.addons.features.sessionrecap

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class SessionStoreTest {

    @TempDir
    lateinit var dir: File

    @BeforeEach
    fun useTempDir() = SessionStore.useDirectory(dir)

    private fun session(start: Long): SessionRecord = SessionRecord().also {
        it.startMs = start
        it.endMs = start + 90 * 60_000L
        it.account = "Alpaka"
        it.accountId = "8f16a1b2-0000-4000-8000-000000000001"
        it.profile = "Kiwi"
        it.islands["Garden"] = 80 * 60_000L
        it.islands[SessionRecord.OUTSIDE] = 10 * 60_000L
        it.coins.gained = 12_500_000.0
        it.coins.lost = 2_000_000.0
        it.coins.deposited = 9_000_000.0
        it.coins.purseStart = 38_429_113.0
        it.coinTimeline += SessionRecord.CoinPoint().also { p -> p.minute = 30; p.net = 4e6 }
        it.skills["Farming"] = 1_234_567.5
        it.approximateSkills += "Farming"
        it.levelUps["Farming"] = SessionRecord.LevelSpan().also { s -> s.from = 59; s.to = 60 }
        it.drops += SessionRecord.Drop().also { d ->
            d.name = "Judgement Core"
            d.kind = "DROP"
            d.tier = "CRAZY RARE"
            d.color = 0xFFAA00
            d.id = "JUDGEMENT_CORE"
            d.price = 98e6
            d.count = 1
            d.minute = 42
        }
        it.slayer["ENDERMAN:4"] = 12
        it.dungeons += SessionRecord.DungeonRun().also { d -> d.floor = "F7"; d.score = 305; d.grade = "S+"; d.seconds = 312 }
        it.kuudra["5"] = 3
        it.profit["Slayer"] = 5e6
    }

    @Test
    fun aSessionComesBackAsItWasSaved() {
        val start = 1_765_814_400_000L
        SessionStore.add(session(start))
        assertEquals(1, dir.listFiles { f -> f.name.endsWith(".json") }!!.size)

        // Read afresh from the folder.
        SessionStore.useDirectory(dir)
        val r = SessionStore.sessions().single()
        assertEquals(start, r.startMs)
        assertEquals("Kiwi", r.profile)
        assertEquals(80 * 60_000L, r.islands["Garden"])
        assertEquals(10_500_000.0, r.coins.net)
        assertEquals(9_000_000.0, r.coins.deposited)
        assertNull(r.coins.purseEnd)
        assertEquals(4e6, r.coinTimeline.single().net)
        assertEquals(1_234_567.5, r.skills["Farming"])
        assertEquals(listOf("Farming"), r.approximateSkills)
        assertEquals(60, r.levelUps["Farming"]!!.to)
        val drop = r.drops.single()
        assertEquals("JUDGEMENT_CORE", drop.id)
        assertEquals(98e6, drop.value)
        assertEquals(12, r.slayer["ENDERMAN:4"])
        assertEquals(312, r.dungeons.single().seconds)
        assertEquals(3, r.kuudra["5"])
        assertEquals(5e6, r.profit["Slayer"])
    }

    @Test
    fun newestFirst() {
        SessionStore.add(session(1_000_000_000_000L))
        SessionStore.add(session(1_000_100_000_000L))
        SessionStore.add(session(1_000_050_000_000L))
        SessionStore.useDirectory(dir)
        assertEquals(listOf(1_000_100_000_000L, 1_000_050_000_000L, 1_000_000_000_000L), SessionStore.sessions().map { it.startMs })
    }

    @Test
    fun anUnreadableFileIsMovedAsideAndTheRestStillRead() {
        SessionStore.add(session(1_000_000_000_000L))
        File(dir, "2026-12-15_17-02-11.json").writeText("{ \"startMs\": 17650")
        SessionStore.useDirectory(dir)
        assertEquals(1, SessionStore.sessions().size)
        assertFalse(File(dir, "2026-12-15_17-02-11.json").exists())
        assertTrue(dir.listFiles()!!.any { it.name.startsWith("2026-12-15_17-02-11.json.corrupt") })
    }

    @Test
    fun whatAFileLeavesOutIsRepaired() {
        val r = SessionStore.parse("""{"startMs": 1765814400000, "skills": null, "drops": [{"name": "Hamster Wheel", "count": 0}, {"tier": "RARE"}], "coins": null}""")
        assertNotNull(r)
        assertTrue(r!!.skills.isEmpty())
        assertEquals(0.0, r.coins.net)
        // A drop without a name is no drop; one without a count is one.
        assertEquals(1, r.drops.single().count)
        assertEquals("DROP", r.drops.single().kind)
    }

    @Test
    fun aFileFromANewerVersionIsReadAsFarAsKnown() {
        val r = SessionStore.parse("""{"version": 7, "startMs": 1765814400000, "endMs": 1765819800000, "mood": {"great": true},
            "skills": {"Farming": 1000.0}}""")!!
        assertEquals(7, r.version)
        assertEquals(1000.0, r.skills["Farming"])
    }

    @Test
    fun noStartIsNoSession() {
        assertNull(SessionStore.parse("""{"endMs": 5}"""))
    }

    @Test
    fun onlyTheNewestAreKept() {
        repeat(SessionStore.KEEP + 3) { SessionStore.add(session(1_000_000_000_000L + it * 3_600_000L)) }
        assertEquals(SessionStore.KEEP, SessionStore.sessions().size)
        assertEquals(SessionStore.KEEP, dir.listFiles { f -> f.name.endsWith(".json") }!!.size)
        // The oldest three went.
        assertEquals(1_000_000_000_000L + 3 * 3_600_000L, SessionStore.sessions().last().startMs)
    }

    @Test
    fun theSessionBeingPlayedSurvivesACrash() {
        val r = session(1_000_000_000_000L).also { it.endMs = 0L; it.savedMs = 1_000_003_600_000L }
        SessionStore.saveCurrent(r)
        SessionStore.useDirectory(dir)
        // Not listed as a finished session.
        assertTrue(SessionStore.sessions().isEmpty())
        val back = SessionStore.takeCurrent()!!
        assertEquals(1_000_003_600_000L, back.savedMs)
        assertNull(SessionStore.takeCurrent())
    }

    @Test
    fun markedSeenIsWrittenAgain() {
        val r = session(1_000_000_000_000L)
        SessionStore.add(r)
        r.seen = true
        SessionStore.update(r)
        SessionStore.useDirectory(dir)
        assertTrue(SessionStore.sessions().single().seen)
    }
}
