package net.alpaka.addons.features.slayer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MinibossAlertTest {

    @Test
    fun currentSpawnLineNamesTheMiniboss() {
        // Hypixel's wording since December 2026, copied from the game log.
        assertEquals("Kindleheart Demon", MinibossAlert.spawnedName("MINIBOSS! A Kindleheart Demon spawned!"))
        assertEquals("Burningsoul Demon", MinibossAlert.spawnedName("§c§lMINIBOSS! §r§eA §r§5Burningsoul Demon §r§espawned!"))
        assertEquals("Atoned Revenant", MinibossAlert.spawnedName("MINIBOSS! An Atoned Revenant spawned!"))
        // The boss line looks alike but is no miniboss.
        assertNull(MinibossAlert.spawnedName("SLAYER BOSS! The Inferno Demonlord IV spawned!"))
        assertNull(MinibossAlert.spawnedName("[MVP+] Someone: MINIBOSS! A Sven Alpha spawned!"))
    }

    @Test
    fun ownSpawnLineNamesTheMiniboss() {
        assertEquals("Sven Alpha", MinibossAlert.spawnedName("SLAYER MINI-BOSS Sven Alpha has spawned!"))
        assertEquals("Atoned Revenant", MinibossAlert.spawnedName("§c§lSLAYER MINI-BOSS §r§5Atoned Revenant §r§chas spawned!"))
        assertEquals("Primal Soul", MinibossAlert.spawnedName("  SLAYER MINI-BOSS Primal Soul has spawned!"))
        // A miniboss nobody knows yet still gets its name shown.
        assertEquals("Howling Wraith", MinibossAlert.spawnedName("SLAYER MINI-BOSS Howling Wraith has spawned!"))
        assertNull(MinibossAlert.spawnedName("SLAYER QUEST STARTED!"))
        assertNull(MinibossAlert.spawnedName("[MVP+] Someone: SLAYER MINI-BOSS Sven Alpha has spawned! lol"))
    }

    @Test
    fun nameTagsOfEverySlayersMinibosses() {
        assertEquals("Pack Enforcer", MinibossAlert.minibossIn("[Lv109] Pack Enforcer 500k/500k❤"))
        assertEquals("Follower Soul", MinibossAlert.minibossIn("§8[§7Lv300§8] §cFollower Soul §a2M§f/§a2M§c❤"))
        assertEquals("Primordial Viscount", MinibossAlert.minibossIn("[Lv400] Primordial Viscount 3M/3M❤"))
        assertEquals("Burningsoul Demon", MinibossAlert.minibossIn("[Lv400] Burningsoul Demon 25M/25M❤"))
        // The bosses and the mobs farmed to summon them are no minibosses.
        assertNull(MinibossAlert.minibossIn("[Lv500] ☠ Packmaster Soul 60M/60M❤"))
        assertNull(MinibossAlert.minibossIn("[Lv377] ☠ Atoned Horror 4.1M/10M❤"))
        assertNull(MinibossAlert.minibossIn("[Lv88] Soul of the Alpha 15k/15k❤"))
    }

    @Test
    fun onlyAnUnhurtTagCountsAsNew() {
        assertTrue(MinibossAlert.atFullHealth("[Lv238] Sven Alpha 2M/2M❤"))
        assertTrue(MinibossAlert.atFullHealth("§8[§7Lv238§8] §cSven Alpha §a2M§f/§a2M§c❤"))
        assertFalse(MinibossAlert.atFullHealth("[Lv238] Sven Alpha 1.4M/2M❤"))
        assertTrue(MinibossAlert.atFullHealth("Sven Alpha"))
    }

    @Test
    fun ourTagIsClaimedByOurLineEitherWayRound() {
        val claims = MinibossAlert.Claims()
        claims.tag("Sven Alpha", 0, 100)
        claims.own("Sven Alpha", 103)
        assertTrue(claims.othersDue(100 + MinibossAlert.CLAIM_TICKS).isEmpty())

        claims.own("Sven Follower", 200)
        claims.tag("Sven Follower", 0, 205)
        assertTrue(claims.othersDue(205 + MinibossAlert.CLAIM_TICKS).isEmpty())
    }

    @Test
    fun anUnclaimedTagIsSomeoneElses() {
        val claims = MinibossAlert.Claims()
        claims.tag("Atoned Revenant", 0xFFAA00, 10)
        assertTrue(claims.othersDue(10 + MinibossAlert.CLAIM_TICKS - 1).isEmpty())
        val due = claims.othersDue(10 + MinibossAlert.CLAIM_TICKS)
        assertEquals(listOf("Atoned Revenant"), due.map { it.name })
        assertTrue(claims.othersDue(100).isEmpty())

        // Our line for another miniboss, or one that came too long ago, claims nothing.
        claims.own("Atoned Revenant", 200)
        claims.tag("Atoned Champion", 0, 201)
        claims.tag("Atoned Revenant", 0, 200 + MinibossAlert.CLAIM_TICKS + 1)
        val later = claims.othersDue(300)
        assertEquals(setOf("Atoned Champion", "Atoned Revenant"), later.map { it.name }.toSet())
    }
}
