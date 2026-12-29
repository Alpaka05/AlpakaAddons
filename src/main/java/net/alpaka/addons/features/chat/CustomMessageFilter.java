package net.alpaka.addons.features.chat;

import net.alpaka.addons.utils.SkyblockUtils;

import java.util.Locale;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * One filter the player made themselves in the Message Filter's sub menu, usually from a message
 * they copied out of the chat. What it does with a message it matches is two separate choices: hide
 * it from the chat, and alert the player with a title or a notification (see {@link MessageAlerts}).
 * Saved in the config as it is, so the fields stay plain.
 */
public final class CustomMessageFilter {

    /** How the filter's text is compared with a message. */
    public enum Mode {
        EQUALS("Equals", "Matches a message that is exactly this text."),
        STARTS_WITH("Starts With", "Matches every message that starts with this text."),
        CONTAINS("Contains", "Matches every message that contains this text anywhere."),
        ENDS_WITH("Ends With", "Matches every message that ends with this text."),
        REGEX("Regex", "A regular expression; it matches anywhere unless anchored with ^ and $.");

        public final String label;
        public final String hint;

        Mode(String label, String hint) {
            this.label = label;
            this.hint = hint;
        }

        public Mode next() {
            Mode[] all = values();
            return all[(ordinal() + 1) % all.length];
        }
    }

    /** What shows up when a message matches. */
    public enum Alert {
        OFF("Off"),
        TITLE("Title"),
        NOTIFICATION("Notification");

        public final String label;

        Alert(String label) {
            this.label = label;
        }
    }

    /** {@link #sound} of an alert that makes none. */
    public static final int NO_SOUND = -1;

    public String text = "";
    public Mode mode = Mode.EQUALS;
    public boolean ignoreCase = false;
    public boolean enabled = true;
    /** On by default: filters saved before there were alerts all hide their message. */
    public boolean hide = true;
    public Alert alert = Alert.OFF;
    /** The alert's own words; blank for the message alone. */
    public String title = "";
    /** Whether the alert shows the message too, or only its own words. */
    public boolean showMessage = true;
    /** Which of the notification sounds goes with the alert, or {@link #NO_SOUND}. */
    public int sound = NO_SOUND;

    // The compiled regex, kept until the text or the case switch changes; not saved.
    private transient Pattern compiled;
    private transient String compiledFrom;
    private transient boolean compiledIgnoreCase;
    private transient boolean invalid;

    // The text as compared, stripped and maybe lower-cased, kept until the text or the case switch
    // changes; every filter is asked about every chat line. Not saved.
    private transient String wanted;
    private transient String wantedFrom;
    private transient boolean wantedIgnoreCase;

    public CustomMessageFilter() {
    }

    public CustomMessageFilter(String text, Mode mode) {
        this.text = text;
        this.mode = mode;
    }

    /** The alert, also for a value in the settings file this version does not know. */
    public Alert alert() {
        return alert == null ? Alert.OFF : alert;
    }

    /** The alert's own words, never null. */
    public String title() {
        return title == null ? "" : title;
    }

    /**
     * Whether this filter is about a color-stripped message.
     *
     * Messages are compared without color codes and outer spaces, and so is the filter's own text
     * unless it is a regex: a message copied with its color codes, or centered with spaces the way
     * Hypixel centers its notices, still matches the line it was copied from.
     */
    public boolean matches(String message) {
        if (!enabled || text == null || text.isBlank() || mode == null) return false;
        if (mode == Mode.REGEX) {
            Pattern pattern = pattern();
            return pattern != null && pattern.matcher(message).find();
        }
        String wanted = wanted();
        if (wanted.isEmpty()) return false;
        String haystack = ignoreCase ? message.toLowerCase(Locale.ROOT) : message;
        return switch (mode) {
            case EQUALS -> haystack.equals(wanted);
            case STARTS_WITH -> haystack.startsWith(wanted);
            case CONTAINS -> haystack.contains(wanted);
            case ENDS_WITH -> haystack.endsWith(wanted);
            case REGEX -> false;
        };
    }

    /** False only for a regex that does not compile; the sub menu marks such a filter. */
    public boolean isValid() {
        return mode != Mode.REGEX || text == null || text.isBlank() || pattern() != null;
    }

    private String wanted() {
        if (wanted == null || !text.equals(wantedFrom) || ignoreCase != wantedIgnoreCase) {
            wantedFrom = text;
            wantedIgnoreCase = ignoreCase;
            String clean = SkyblockUtils.cleanColor(text);
            wanted = ignoreCase ? clean.toLowerCase(Locale.ROOT) : clean;
        }
        return wanted;
    }

    private Pattern pattern() {
        if (!text.equals(compiledFrom) || ignoreCase != compiledIgnoreCase) {
            compiledFrom = text;
            compiledIgnoreCase = ignoreCase;
            try {
                compiled = Pattern.compile(text, ignoreCase ? Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE : 0);
                invalid = false;
            } catch (PatternSyntaxException e) {
                compiled = null;
                invalid = true;
            }
        }
        return invalid ? null : compiled;
    }
}
