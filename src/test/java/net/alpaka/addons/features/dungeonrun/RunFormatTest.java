package net.alpaka.addons.features.dungeonrun;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RunFormatTest {

    @Test
    void clock() {
        assertEquals("3:10", RunFormat.clock(190_000));
        assertEquals("3:10", RunFormat.clock(190_999));
        assertEquals("0:00", RunFormat.clock(0));
        assertEquals("0:00", RunFormat.clock(-500));
        assertEquals("12:05", RunFormat.clock(725_000));
        assertEquals("1:02:05", RunFormat.clock(3_725_000));
    }

    @Test
    void delta() {
        assertEquals("-4.2", RunFormat.delta(-4_200));
        assertEquals("+12.0", RunFormat.delta(12_000));
        assertEquals("+1:03.4", RunFormat.delta(63_400));
        assertEquals("-2:07.0", RunFormat.delta(-127_000));
        assertEquals("±0.0", RunFormat.delta(0));
        assertEquals("±0.0", RunFormat.delta(40));
        assertEquals("+0.1", RunFormat.delta(60));
    }

    @Test
    void deltaSeconds() {
        assertEquals("+12.0s", RunFormat.deltaSeconds(12_000));
        assertEquals("-4.2s", RunFormat.deltaSeconds(-4_200));
        assertEquals("+1:03.4", RunFormat.deltaSeconds(63_400));
    }

    @Test
    void deltaWords() {
        assertEquals("12.3s faster than", RunFormat.deltaWords(-12_300));
        assertEquals("2:07 slower than", RunFormat.deltaWords(127_000));
        assertEquals("as fast as", RunFormat.deltaWords(30));
    }

    @Test
    void axisSteps() {
        // A 3:10 run 400 pixels wide: labels every 30 seconds keep 40 pixels apart.
        assertEquals(30_000, RunFormat.axisStep(190_000, 400, 40));
        assertEquals(60_000, RunFormat.axisStep(190_000, 200, 40));
        assertEquals(5_000, RunFormat.axisStep(30_000, 400, 40));
        assertEquals(5_000, RunFormat.axisStep(0, 400, 40));
        assertEquals(3_600_000, RunFormat.axisStep(36_000_000, 10, 40));
    }

    @Test
    void whenARunWasPlayed() {
        ZoneId utc = ZoneOffset.UTC;
        long now = LocalDateTime.parse("2026-12-15T21:00:00").toInstant(ZoneOffset.UTC).toEpochMilli();
        assertEquals("Today 18:02", RunFormat.played(LocalDateTime.parse("2026-12-15T18:02:10").toInstant(ZoneOffset.UTC).toEpochMilli(), now, utc));
        assertEquals("Yesterday 23:59", RunFormat.played(LocalDateTime.parse("2026-12-14T23:59:00").toInstant(ZoneOffset.UTC).toEpochMilli(), now, utc));
        assertEquals("Dec 12 20:11", RunFormat.played(LocalDateTime.parse("2026-12-12T20:11:00").toInstant(ZoneOffset.UTC).toEpochMilli(), now, utc));
        // The day is the player's own: 23:30 UTC is already tomorrow in Berlin.
        long lateEvening = LocalDateTime.parse("2026-12-14T23:30:00").toInstant(ZoneOffset.UTC).toEpochMilli();
        assertEquals("Today 00:30", RunFormat.played(lateEvening, now, ZoneId.of("Europe/Berlin")));
    }
}
