package net.alpaka.addons.features.dps

import net.alpaka.addons.features.damagetags.DamageTagFeature
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

/**
 * The amounts behind Hypixel's damage numbers. The names are real ones, as the fight log of six
 * Inferno Demonlord IV bosses (December 2026) recorded them: plain hits in gray, crits with their
 * stars and a color per digit, the gold, green, blue and black of other damage kinds, and the marks
 * after the number (Ring of Love's heart, the + and the Guardian's mark).
 */
class SplashDamageTest {

    @ParameterizedTest(name = "{0} -> {1} crit {2}")
    @CsvSource(
        delimiter = '|',
        value = [
            "§7152                                | 152       | false",
            "§769                                 | 69        | false",
            "§78,892                              | 8892      | false",
            "§71,971,031                          | 1971031   | false",
            "§6373,116                            | 373116    | false",
            "§61                                  | 1         | false",
            "§224,436                             | 24436     | false",
            "§91,002,381                          | 1002381   | false",
            "§01,021,259                          | 1021259   | false",
            "§63,778,438ﬗ                         | 3778438   | false",
            "§f✧§f4§e,§61§c4§c5§f,§f7§e3§65§c✧     | 4145735   | true",
            "§f✧§f2§e9§6,§c4§c9§f3§f✧             | 29493     | true",
            "§f✧§f1§e0§64§c,§c5§f4§f4§e✧          | 104544    | true",
            "§f✧§f1§e2§6,§c0§c7§f8§f,§e2§65§c0§c✧ | 12078250  | true",
            "§f✧§f4§e,§60§c7§c7§f,§f6§e0§64§c✧§d❤  | 4077604   | true",
            "§f✧§f3§e5§65§c,§c3§f8§f0§e✧+         | 355380    | true",
        ],
    )
    fun readsRealNumbers(name: String, amount: Long, crit: Boolean) {
        val splash = DamageTagFeature.parseDamageTag(name.trim())
        requireNotNull(splash) { "not read as a splash: $name" }
        assertEquals(crit, splash.crit)
        assertEquals(amount, SplashDamage.amount(splash.number))
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource(
        delimiter = '|',
        value = [
            "139k    | 139000",
            "139.9k  | 139900",
            "1.5M    | 1500000",
            "2.25m   | 2250000",
            "3B      | 3000000000",
            "12.345k | 12345",
            "999     | 999",
        ],
    )
    fun readsHypixelsShortForm(number: String, amount: Long) {
        assertEquals(amount, SplashDamage.amount(number.trim()))
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', value = ["k", "1.2.3k", ".5M", "5.M", "12a", "1,2k"])
    fun refusesWhatIsNoNumber(number: String) {
        assertNull(SplashDamage.amount(number))
    }
}
