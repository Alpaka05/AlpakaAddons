package net.alpaka.addons.config;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The onboarding's Recommended start switches features on after switching them all off, so every
 * switch it turns on has to be one Disable All Features covers: anything else would be a setting,
 * changed behind the player's back. Read from the source, as DisableAllFeaturesTest does.
 */
class RecommendedFeaturesTest {
    private static final Path SOURCE = Path.of("src/main/java/net/alpaka/addons/config/AlpakaConfig.java");
    private static final Pattern ASSIGNMENT = Pattern.compile("this\\.(\\w+)\\s*=\\s*([^;]+);");

    private static String body(String source, String method) {
        int start = source.indexOf("public void " + method + "()");
        assertTrue(start >= 0, method + " not found");
        int end = source.indexOf("\n    }\n", start);
        assertTrue(end >= 0, "end of " + method + " not found");
        return source.substring(start, end);
    }

    @Test
    void onlyTurnsOnFeatureSwitches() throws IOException {
        // Git on Windows may check the source out with CRLF, and body() looks for a bare line feed.
        String source = Files.readString(SOURCE).replace("\r\n", "\n");
        Set<String> disabled = new HashSet<>();
        Matcher all = ASSIGNMENT.matcher(body(source, "disableAllFeatures"));
        while (all.find()) disabled.add(all.group(1));

        Matcher on = ASSIGNMENT.matcher(body(source, "applyRecommendedFeatures"));
        int count = 0;
        while (on.find()) {
            String field = on.group(1);
            if (field.equals("allowApiCalls")) continue;
            assertTrue(disabled.contains(field), field + " is not a switch Disable All Features covers");
            assertTrue(on.group(2).trim().equals("true"), field + " should be switched on");
            count++;
        }
        assertTrue(count > 10);
        assertFalse(body(source, "applyRecommendedFeatures").contains("this.allowApiCalls = true"));
    }
}
