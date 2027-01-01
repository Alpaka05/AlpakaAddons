package net.alpaka.addons.features.hitmarker;

import net.alpaka.addons.features.hitmarker.HitAttribution.Answer;
import net.alpaka.addons.features.hitmarker.HitAttribution.Sign;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Which hits and kills are the player's. The times follow the game logs: the server's answer to a
 * swing comes about 180 ms after it, the hurt animation and the damage number of one hit together or
 * a tick apart, and the death of a mob in the same batch as the hit that killed it.
 */
class HitAttributionTest {

    private static final int ZOMBIE = 1224473;
    private static final int OTHER = 1224510;

    @Test
    void aSwingAnsweredByTheHurtAnimationIsAHit() {
        HitAttribution hits = new HitAttribution();
        hits.attack(ZOMBIE, 0);
        assertEquals(Answer.NEW_HIT, hits.answer(ZOMBIE, Sign.HURT, 180));
    }

    @Test
    void aSwingAnsweredByADamageNumberIsAHit() {
        HitAttribution hits = new HitAttribution();
        hits.attack(ZOMBIE, 0);
        assertEquals(Answer.NEW_HIT, hits.answer(ZOMBIE, Sign.NUMBER, 175));
    }

    @Test
    void damageWithoutASwingIsNobodysHit() {
        HitAttribution hits = new HitAttribution();
        assertEquals(Answer.NONE, hits.answer(ZOMBIE, Sign.HURT, 180));
        assertEquals(Answer.NONE, hits.answer(ZOMBIE, Sign.NUMBER, 190));
    }

    @Test
    void damageOnAnotherMobDoesNotAnswerTheSwing() {
        HitAttribution hits = new HitAttribution();
        hits.attack(ZOMBIE, 0);
        assertEquals(Answer.NONE, hits.answer(OTHER, Sign.HURT, 180));
        assertEquals(Answer.NEW_HIT, hits.answer(ZOMBIE, Sign.HURT, 200));
    }

    @Test
    void aSwingIsOnlyAnsweredWithinItsWindow() {
        HitAttribution hits = new HitAttribution();
        hits.attack(ZOMBIE, 0);
        assertEquals(Answer.NONE, hits.answer(ZOMBIE, Sign.HURT, HitAttribution.ATTACK_WINDOW_MS + 1));

        hits.attack(ZOMBIE, 2000);
        assertEquals(Answer.NEW_HIT, hits.answer(ZOMBIE, Sign.HURT, 2000 + HitAttribution.ATTACK_WINDOW_MS));
    }

    @Test
    void oneSwingIsAnsweredOnce() {
        // A party hitting the same mob: its next hurt animation is a teammate's, not a second hit.
        HitAttribution hits = new HitAttribution();
        hits.attack(ZOMBIE, 0);
        assertEquals(Answer.NEW_HIT, hits.answer(ZOMBIE, Sign.HURT, 180));
        assertEquals(Answer.NONE, hits.answer(ZOMBIE, Sign.HURT, 400));
    }

    @Test
    void theOtherSignOfTheSameHitAnswersNothing() {
        HitAttribution hits = new HitAttribution();
        hits.attack(ZOMBIE, 0);
        assertEquals(Answer.NEW_HIT, hits.answer(ZOMBIE, Sign.HURT, 180));
        assertEquals(Answer.SAME_HIT, hits.answer(ZOMBIE, Sign.NUMBER, 200));
        // A third sign belongs to nobody: the hit already has both of its own.
        assertEquals(Answer.NONE, hits.answer(ZOMBIE, Sign.NUMBER, 210));
    }

    @Test
    void theNumberMayComeBeforeTheHurtAnimation() {
        HitAttribution hits = new HitAttribution();
        hits.attack(ZOMBIE, 0);
        assertEquals(Answer.NEW_HIT, hits.answer(ZOMBIE, Sign.NUMBER, 180));
        assertEquals(Answer.SAME_HIT, hits.answer(ZOMBIE, Sign.HURT, 181));
    }

    @Test
    void signsTooFarApartAreNotOneHit() {
        HitAttribution hits = new HitAttribution();
        hits.attack(ZOMBIE, 0);
        assertEquals(Answer.NEW_HIT, hits.answer(ZOMBIE, Sign.HURT, 180));
        assertEquals(Answer.NONE, hits.answer(ZOMBIE, Sign.NUMBER, 180 + HitAttribution.PAIR_MS + 1));
    }

    @Test
    void fastSwingsAreAnsweredOneByOne() {
        // Clicking every 100 ms: each hit's two signs answer its own swing, never the next one.
        HitAttribution hits = new HitAttribution();
        hits.attack(ZOMBIE, 0);
        hits.attack(ZOMBIE, 100);
        hits.attack(ZOMBIE, 200);
        assertEquals(Answer.NEW_HIT, hits.answer(ZOMBIE, Sign.HURT, 180));
        assertEquals(Answer.SAME_HIT, hits.answer(ZOMBIE, Sign.NUMBER, 182));
        assertEquals(Answer.NEW_HIT, hits.answer(ZOMBIE, Sign.HURT, 280));
        assertEquals(Answer.SAME_HIT, hits.answer(ZOMBIE, Sign.NUMBER, 285));
        assertEquals(Answer.NEW_HIT, hits.answer(ZOMBIE, Sign.NUMBER, 380));
        assertEquals(Answer.SAME_HIT, hits.answer(ZOMBIE, Sign.HURT, 381));
        assertEquals(Answer.NONE, hits.answer(ZOMBIE, Sign.HURT, 480));
    }

    @Test
    void aDeathRightAfterAHitIsAKill() {
        HitAttribution hits = new HitAttribution();
        hits.attack(ZOMBIE, 0);
        hits.answer(ZOMBIE, Sign.HURT, 180);
        assertTrue(hits.died(ZOMBIE, 181));
    }

    @Test
    void aKillIsCountedOnce() {
        // The death event and the health reading zero both report the same death.
        HitAttribution hits = new HitAttribution();
        hits.attack(ZOMBIE, 0);
        hits.answer(ZOMBIE, Sign.HURT, 180);
        assertTrue(hits.died(ZOMBIE, 181));
        assertFalse(hits.died(ZOMBIE, 230));
    }

    @Test
    void aDeathLongAfterTheHitIsNoKill() {
        // Bleeding out from somebody else's hits, or a teammate finishing it off.
        HitAttribution hits = new HitAttribution();
        hits.attack(ZOMBIE, 0);
        hits.answer(ZOMBIE, Sign.HURT, 180);
        assertFalse(hits.died(ZOMBIE, 180 + HitAttribution.KILL_WINDOW_MS + 1));
    }

    @Test
    void aDeathWhileTheSwingIsOnItsWayIsAKill() {
        // The killing hit can come back as the death alone, with no hurt animation before it.
        HitAttribution hits = new HitAttribution();
        hits.attack(ZOMBIE, 0);
        assertTrue(hits.died(ZOMBIE, 180));
        assertFalse(hits.died(ZOMBIE, 200));
        // The swing is used up by the kill.
        assertEquals(Answer.NONE, hits.answer(ZOMBIE, Sign.HURT, 220));
    }

    @Test
    void aMobThePlayerNeverHitDiesWithoutAKill() {
        HitAttribution hits = new HitAttribution();
        hits.attack(ZOMBIE, 0);
        hits.answer(ZOMBIE, Sign.HURT, 180);
        assertFalse(hits.died(OTHER, 190));
    }

    @Test
    void anArrowsHitCanBeAKill() {
        HitAttribution hits = new HitAttribution();
        hits.landed(OTHER, Sign.HURT, 1000);
        assertEquals(Answer.SAME_HIT, hits.answer(OTHER, Sign.NUMBER, 1020));
        assertTrue(hits.died(OTHER, 1040));
    }

    @Test
    void anAbilityShowsOneMarkerPerUse() {
        HitAttribution hits = new HitAttribution();
        assertFalse(hits.answerAbility(100));
        hits.abilityUsed(1000);
        assertTrue(hits.answerAbility(1190));
        assertFalse(hits.answerAbility(1195));
        hits.abilityUsed(1400);
        assertTrue(hits.answerAbility(1590));
    }

    @Test
    void anAbilitysNumbersOnlyCountWithinItsWindow() {
        HitAttribution hits = new HitAttribution();
        hits.abilityUsed(0);
        assertTrue(hits.inAbilityWindow(HitAttribution.ABILITY_WINDOW_MS));
        assertFalse(hits.answerAbility(HitAttribution.ABILITY_WINDOW_MS + 1));
    }

    @Test
    void damageNumbersAreOnlyWantedWhileTheyCanMeanSomething() {
        HitAttribution hits = new HitAttribution();
        assertFalse(hits.wantsDamageNumbers(0));
        hits.attack(ZOMBIE, 0);
        assertTrue(hits.wantsDamageNumbers(10));
        hits.answer(ZOMBIE, Sign.HURT, 180);
        // The hurt animation came alone so far; the number may still make it a crit.
        assertTrue(hits.wantsDamageNumbers(200));
        assertFalse(hits.wantsDamageNumbers(180 + HitAttribution.PAIR_MS + 1));

        hits.abilityUsed(5000);
        assertTrue(hits.wantsDamageNumbers(5100));
    }

    @Test
    void theCandidatesAreTheSwungAtAndTheFreshlyHit() {
        HitAttribution hits = new HitAttribution();
        hits.attack(ZOMBIE, 0);
        hits.landed(OTHER, Sign.HURT, 50);
        assertEquals(List.of(ZOMBIE, OTHER), sorted(visitNumbers(hits, 60)));
        assertEquals(List.of(ZOMBIE, OTHER), sorted(visitKills(hits, 60)));

        // Once the number came, a hit is no candidate for another one, but its death still counts.
        hits.answer(OTHER, Sign.NUMBER, 70);
        assertEquals(List.of(ZOMBIE), sorted(visitNumbers(hits, 80)));
        assertEquals(List.of(ZOMBIE, OTHER), sorted(visitKills(hits, 80)));
    }

    @Test
    void pruningForgetsWhatCanNoLongerCount() {
        HitAttribution hits = new HitAttribution();
        hits.attack(ZOMBIE, 0);
        hits.landed(OTHER, Sign.HURT, 0);
        assertFalse(hits.isIdle(10));
        hits.prune(HitAttribution.ATTACK_WINDOW_MS + 1);
        assertTrue(hits.isIdle(HitAttribution.ATTACK_WINDOW_MS + 1));
    }

    @Test
    void clearForgetsEverything() {
        HitAttribution hits = new HitAttribution();
        hits.attack(ZOMBIE, 0);
        hits.abilityUsed(0);
        hits.clear();
        assertTrue(hits.isIdle(1));
        assertEquals(Answer.NONE, hits.answer(ZOMBIE, Sign.HURT, 180));
        assertFalse(hits.answerAbility(100));
    }

    private static List<Integer> visitNumbers(HitAttribution hits, long now) {
        List<Integer> seen = new ArrayList<>();
        hits.forEachNumberCandidate(now, seen::add);
        return seen;
    }

    private static List<Integer> visitKills(HitAttribution hits, long now) {
        List<Integer> seen = new ArrayList<>();
        hits.forEachKillCandidate(now, seen::add);
        return seen;
    }

    private static List<Integer> sorted(List<Integer> ids) {
        return ids.stream().distinct().sorted().toList();
    }
}
