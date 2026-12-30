package net.alpaka.addons.features.chat;

import com.google.gson.Gson;
import net.alpaka.addons.features.chat.CustomMessageFilter.Alert;
import net.alpaka.addons.features.chat.CustomMessageFilter.Mode;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Message Filter's alerts: hiding and alerting are two choices that do not touch each other. */
class MessageAlertsTest {
    private static final String LINE = "Your Bonzo's Mask saved your life!";

    private static CustomMessageFilter filter(String text, boolean hide, Alert alert) {
        CustomMessageFilter filter = new CustomMessageFilter(text, Mode.CONTAINS);
        filter.hide = hide;
        filter.alert = alert;
        return filter;
    }

    @Test
    void hidingAndAlertingAreIndependent() {
        CustomMessageFilter hideOnly = filter("Bonzo", true, Alert.OFF);
        assertTrue(MessageFilterFeature.matchesCustom(LINE, List.of(hideOnly)));
        assertNull(MessageAlerts.alertFor(LINE, List.of(hideOnly)));

        CustomMessageFilter alertOnly = filter("Bonzo", false, Alert.TITLE);
        assertFalse(MessageFilterFeature.matchesCustom(LINE, List.of(alertOnly)));
        assertSame(alertOnly, MessageAlerts.alertFor(LINE, List.of(alertOnly)));

        CustomMessageFilter both = filter("Bonzo", true, Alert.NOTIFICATION);
        assertTrue(MessageFilterFeature.matchesCustom(LINE, List.of(both)));
        assertSame(both, MessageAlerts.alertFor(LINE, List.of(both)));
    }

    @Test
    void theFirstAlertingFilterWinsAndOffOnesNeverDo() {
        CustomMessageFilter off = filter("Bonzo", false, Alert.TITLE);
        off.enabled = false;
        CustomMessageFilter first = filter("Mask", false, Alert.TITLE);
        CustomMessageFilter second = filter("life", false, Alert.NOTIFICATION);
        assertSame(first, MessageAlerts.alertFor(LINE, Arrays.asList(null, off, filter("Bonzo", true, Alert.OFF), first, second)));
        assertNull(MessageAlerts.alertFor("Party > Someone: hi", List.of(first, second)));
    }

    @Test
    void aFilterSavedBeforeThereWereAlertsStillOnlyHides() {
        CustomMessageFilter old = new Gson().fromJson(
                "{\"text\": \"Bonzo\", \"mode\": \"CONTAINS\", \"ignoreCase\": false, \"enabled\": true}", CustomMessageFilter.class);
        assertTrue(old.hide);
        assertEquals(Alert.OFF, old.alert());
        assertEquals("", old.title());
        assertEquals(CustomMessageFilter.NO_SOUND, old.sound);
        assertTrue(old.showMessage);
    }

    @Test
    void anAlertWithoutTheMessageAlwaysHasWords() {
        CustomMessageFilter title = filter("Bonzo", false, Alert.TITLE);
        assertNull(MessageAlerts.headingOf(title));
        title.showMessage = false;
        assertEquals(MessageAlerts.DEFAULT_HEADING, MessageAlerts.headingOf(title));
        title.title = " Bonzo Popped! ";
        assertEquals("Bonzo Popped!", MessageAlerts.headingOf(title));
        assertEquals(MessageAlerts.DEFAULT_HEADING, MessageAlerts.headingOf(filter("Bonzo", false, Alert.NOTIFICATION)));
    }

    @Test
    void anAlertThisVersionDoesNotKnowIsNone() {
        CustomMessageFilter unknown = new Gson().fromJson("{\"text\": \"Bonzo\", \"mode\": \"CONTAINS\", \"alert\": \"HOLOGRAM\"}",
                CustomMessageFilter.class);
        assertEquals(Alert.OFF, unknown.alert());
        assertNull(MessageAlerts.alertFor(LINE, List.of(unknown)));
    }

    @Test
    void aCenteredMessageOfSeveralLinesBecomesOne() {
        String tidy = MessageAlerts.tidy(Component.literal("§e      You have §b4 §erewards!\n          >>> CLICK <<<  ")).getString();
        // Without the codes, but not through cleanColor, which would strip the ends itself.
        assertEquals("You have 4 rewards! >>> CLICK <<<", tidy.replaceAll("§.", ""));
        assertEquals("", MessageAlerts.tidy(Component.literal("   \n ")).getString());
    }

    @Test
    void tidyingKeepsEveryPartsColorAndTheSpaceBetween() {
        Component tidy = MessageAlerts.tidy(Component.literal("  Your ").withStyle(ChatFormatting.GREEN)
                .append(Component.literal("Mask ").withStyle(ChatFormatting.BLUE)).append(Component.literal(" saved you")));
        assertEquals("Your Mask saved you", tidy.getString());
        StringBuilder colors = new StringBuilder();
        tidy.visitWithoutResult((style, text) -> {
            colors.append(style.getColor()).append('=').append(text.trim()).append(';');
            return Optional.empty();
        }, net.minecraft.network.chat.Style.EMPTY);
        assertEquals("green=Your;blue=Mask;green=saved you;", colors.toString());
    }

    @Test
    void aTextTakesTheLargestScaleItFitsAt() {
        int[] scales = {4, 3, 2};
        assertEquals(4, MessageAlerts.scaleFor(100, 400, scales));
        assertEquals(3, MessageAlerts.scaleFor(101, 400, scales));
        assertEquals(2, MessageAlerts.scaleFor(1000, 400, scales));
    }
}
