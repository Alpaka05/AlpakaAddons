package net.alpaka.addons.features.market;

import net.alpaka.addons.utils.SkyblockUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Which item names to offer under a search while it is typed, best first.
 *
 * A name that starts with what was typed comes first, then one where every typed word starts a
 * word of the name ("dark clay" for Dark Claymore), then one whose initials it is ("aotd" for
 * Aspect of the Dragons, as players write it), then one that merely contains it. Within each, the
 * shorter name first: it is the closer match.
 */
public final class SearchSuggestions {
    private SearchSuggestions() {}

    /**
     * A name and the stretches of it that matched, for the dropdown to light up: pairs of start and
     * end, in order, not overlapping.
     */
    public record Match(String name, int[] ranges) {}

    /** Pre-split query so rank() does not split/replace the query once per candidate name. */
    private record PreparedQuery(String text, String[] tokens, String compact) {
        static PreparedQuery of(String q) {
            String[] tokens = splitSpaces(q);
            String compact = stripSpaces(q);
            return new PreparedQuery(q, tokens, compact);
        }
    }

    private record Scored(String name, int score, PreparedQuery matched, int matchAt) {}

    public static List<Match> rank(String query, Collection<String> names, int limit) {
        String q = normalize(query);
        if (q.isEmpty() || limit <= 0) return List.of();
        PreparedQuery primary = PreparedQuery.of(q);
        // Levels are written in Roman numerals (Chimera IV, Tidal Rune III); "chimera 4" means the same.
        String roman = romanLevels(q);
        PreparedQuery alt = roman.equals(q) ? null : PreparedQuery.of(roman);

        boolean shareFirstToken = alt != null && alt.tokens[0].equals(primary.tokens[0]);
        List<Scored> scored = new ArrayList<>();
        // Deduplicate only matched items: two case-insensitively equal names have the exact same score,
        // so non-matching items never need to be lowercased or inserted into the seen set.
        Set<String> seen = new HashSet<>();
        for (String name : names) {
            if (name == null || name.isEmpty()) continue;
            char c0 = name.charAt(0);
            if ((c0 <= ' ' || c0 >= 128) && name.isBlank()) continue;
            // Non-ASCII names fall back to Locale.ROOT lowercasing so 1-to-many folds (İ) and
            // context-sensitive folds (final sigma) keep exact scoring and highlight indices.
            String target = isAscii(name) ? name : name.toLowerCase(Locale.ROOT);
            int firstTokAt = primary.tokens.length == 1
                    ? indexOfIgnoreCase(target, primary.text, 0)
                    : indexOfIgnoreCase(target, primary.tokens[0], 0);
            int atPrimary;
            int scorePrimary;
            if (primary.tokens.length == 1) {
                atPrimary = firstTokAt;
                scorePrimary = scoreSingleToken(target, primary, atPrimary);
            } else if (firstTokAt < 0) {
                atPrimary = -1;
                scorePrimary = primary.compact.length() >= 2 && startsWithInitialsIgnoreCase(target, primary.compact) ? 3 : -1;
            } else {
                atPrimary = indexOfIgnoreCase(target, primary.text, firstTokAt);
                scorePrimary = scoreMultiToken(target, primary, atPrimary, firstTokAt);
            }
            int bestScore = scorePrimary;
            PreparedQuery bestQuery = primary;
            int bestAt = atPrimary;
            if (alt != null && bestScore != 0) {
                int atAlt;
                int scoreAlt;
                if (alt.tokens.length == 1) {
                    atAlt = indexOfIgnoreCase(target, alt.text, 0);
                    scoreAlt = scoreSingleToken(target, alt, atAlt);
                } else {
                    int altFirst = shareFirstToken ? firstTokAt : indexOfIgnoreCase(target, alt.tokens[0], 0);
                    if (altFirst < 0) {
                        atAlt = -1;
                        scoreAlt = alt.compact.length() >= 2 && startsWithInitialsIgnoreCase(target, alt.compact) ? 3 : -1;
                    } else {
                        atAlt = indexOfIgnoreCase(target, alt.text, altFirst);
                        scoreAlt = scoreMultiToken(target, alt, atAlt, altFirst);
                    }
                }
                if (scoreAlt >= 0 && (bestScore < 0 || scoreAlt < bestScore)) {
                    bestScore = scoreAlt;
                    bestQuery = alt;
                    bestAt = atAlt;
                }
            }
            if (bestScore < 0) continue;
            String lowerName = target == name ? fastLower(name) : target;
            if (!seen.add(lowerName)) continue;
            scored.add(new Scored(name, bestScore, bestQuery, bestAt));
        }
        scored.sort(Comparator.comparingInt(Scored::score)
                .thenComparingInt(s -> s.name().length())
                .thenComparing(Scored::name, String.CASE_INSENSITIVE_ORDER));
        int take = Math.min(limit, scored.size());
        List<Match> out = new ArrayList<>(take);
        for (int i = 0; i < take; i++) {
            Scored s = scored.get(i);
            out.add(new Match(s.name(), rangesFor(fastLower(s.name()), s.matched(), s.score(), s.matchAt())));
        }
        return out;
    }

    private static boolean isAscii(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) >= 128) return false;
        }
        return true;
    }

    /** Lowercases a single char consistently with Locale.ROOT for ASCII and BMP characters. */
    private static char lowerChar(char c) {
        if (c >= 'A' && c <= 'Z') return (char) (c + 32);
        return c < 128 ? c : Character.toLowerCase(c);
    }

    private static boolean isLetterOrDigitFast(char c) {
        if (c < 128) {
            return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9');
        }
        return Character.isLetterOrDigit(c);
    }

    /** Zero-allocation case-insensitive indexOf where {@code lowerNeedle} is already lowercase. */
    private static int indexOfIgnoreCase(String haystack, String lowerNeedle, int from) {
        int hLen = haystack.length();
        int nLen = lowerNeedle.length();
        if (nLen == 0) return Math.min(from, hLen);
        int max = hLen - nLen;
        if (from > max) return -1;
        char first = lowerNeedle.charAt(0);
        // For ASCII letters other than 'i' and 'k' (which have non-ASCII uppercase folds İ/K),
        // (c | 32) == first matches exact upper/lower ASCII in a single branchless operation.
        if (first >= 'a' && first <= 'z' && first != 'i' && first != 'k') {
            for (int i = from; i <= max; i++) {
                if ((haystack.charAt(i) | 32) != first) continue;
                int j = 1;
                while (j < nLen && lowerChar(haystack.charAt(i + j)) == lowerNeedle.charAt(j)) j++;
                if (j == nLen) return i;
            }
            return -1;
        }
        char firstUpper = (first >= 'a' && first <= 'z') ? (char) (first - 32) : first;
        for (int i = from; i <= max; i++) {
            char c = haystack.charAt(i);
            if (c != first && c != firstUpper && (c < 128 || Character.toLowerCase(c) != first)) continue;
            int j = 1;
            while (j < nLen && lowerChar(haystack.charAt(i + j)) == lowerNeedle.charAt(j)) j++;
            if (j == nLen) return i;
        }
        return -1;
    }

    /** Single-token score reusing the already-computed first substring position {@code at}. */
    private static int scoreSingleToken(String name, PreparedQuery q, int at) {
        if (at == 0) return name.length() == q.text.length() ? 0 : 1;
        if (at > 0) {
            if (!isLetterOrDigitFast(name.charAt(at - 1)) || wordStartIgnoreCase(name, q.text, at + 1) >= 0) return 2;
            if (q.compact.length() >= 2 && startsWithInitialsIgnoreCase(name, q.compact)) return 3;
            return 4;
        }
        if (q.compact.length() >= 2 && startsWithInitialsIgnoreCase(name, q.compact)) return 3;
        return -1;
    }

    /** Multi-token score reusing {@code firstTokAt} (>= 0) for token 0. */
    private static int scoreMultiToken(String name, PreparedQuery q, int at, int firstTokAt) {
        if (at == 0) return name.length() == q.text.length() ? 0 : 1;
        if (wordPrefixesIgnoreCase(name, q.tokens, firstTokAt)) return 2;
        if (q.compact.length() >= 2 && startsWithInitialsIgnoreCase(name, q.compact)) return 3;
        if (at > 0) return 4;
        return -1;
    }

    private static boolean wordPrefixesIgnoreCase(String name, String[] tokens, int firstTokAt) {
        if (firstTokAt > 0 && isLetterOrDigitFast(name.charAt(firstTokAt - 1))
                && wordStartIgnoreCase(name, tokens[0], firstTokAt + 1) < 0) {
            return false;
        }
        for (int t = 1; t < tokens.length; t++) {
            if (wordStartIgnoreCase(name, tokens[t], 0) < 0) return false;
        }
        return true;
    }

    private static int wordStartIgnoreCase(String name, String lowerToken, int from) {
        int len = name.length();
        while (from <= len) {
            int at = indexOfIgnoreCase(name, lowerToken, from);
            if (at < 0) return -1;
            if (at == 0 || !isLetterOrDigitFast(name.charAt(at - 1))) return at;
            from = at + 1;
        }
        return -1;
    }

    private static boolean startsWithInitialsIgnoreCase(String name, String lowerPrefix) {
        int need = lowerPrefix.length();
        int matched = 0;
        boolean wordStart = true;
        int len = name.length();
        for (int i = 0; i < len; i++) {
            char c = name.charAt(i);
            if (isLetterOrDigitFast(c)) {
                if (wordStart) {
                    if (lowerChar(c) != lowerPrefix.charAt(matched)) return false;
                    if (++matched == need) return true;
                }
                wordStart = false;
            } else if (c == ' ' || c == '-') {
                wordStart = true;
            }
        }
        return false;
    }

    /** Fast ASCII lowercase with exact Locale.ROOT fallback for non-ASCII strings. */
    private static String fastLower(String s) {
        int len = s.length();
        int firstUpper = -1;
        for (int i = 0; i < len; i++) {
            char c = s.charAt(i);
            if (c >= 128) return s.toLowerCase(Locale.ROOT);
            if (c >= 'A' && c <= 'Z') {
                firstUpper = i;
                break;
            }
        }
        if (firstUpper < 0) return s;
        char[] chars = s.toCharArray();
        for (int i = firstUpper; i < len; i++) {
            char c = chars[i];
            if (c >= 128) return s.toLowerCase(Locale.ROOT);
            if (c >= 'A' && c <= 'Z') chars[i] = (char) (c + 32);
        }
        return new String(chars);
    }

    /** Computes highlight ranges only for the winning top-N entries. */
    private static int[] rangesFor(String n, PreparedQuery q, int score, int at) {
        return switch (score) {
            case 0, 1 -> new int[] {0, q.text.length()};
            case 2 -> tokenRanges(n, q.tokens);
            case 3 -> initialRanges(n, q.compact.length());
            default -> new int[] {at, at + q.text.length()};
        };
    }

    private static String[] splitSpaces(String q) {
        int count = 1;
        int len = q.length();
        for (int i = 0; i < len; i++) {
            if (q.charAt(i) == ' ') count++;
        }
        if (count == 1) return new String[] {q};
        String[] parts = new String[count];
        int p = 0, start = 0;
        for (int i = 0; i < len; i++) {
            if (q.charAt(i) == ' ') {
                parts[p++] = q.substring(start, i);
                start = i + 1;
            }
        }
        parts[p] = q.substring(start);
        return parts;
    }

    private static String stripSpaces(String q) {
        int sp = q.indexOf(' ');
        if (sp < 0) return q;
        StringBuilder sb = new StringBuilder(q.length() - 1);
        sb.append(q, 0, sp);
        for (int i = sp + 1; i < q.length(); i++) {
            char c = q.charAt(i);
            if (c != ' ') sb.append(c);
        }
        return sb.toString();
    }

    /** The query with every number after the first word as a lowercase Roman numeral: "chimera 4" is "chimera iv". */
    static String romanLevels(String q) {
        int firstSpace = q.indexOf(' ');
        if (firstSpace < 0) return q;
        String[] words = splitSpaces(q);
        boolean changed = false;
        for (int i = 1; i < words.length; i++) {
            String w = words[i];
            int wl = w.length();
            if ((wl == 1 && w.charAt(0) >= '1' && w.charAt(0) <= '9')
                    || (wl == 2 && w.charAt(0) >= '1' && w.charAt(0) <= '9' && w.charAt(1) >= '0' && w.charAt(1) <= '9')) {
                int val = wl == 1 ? (w.charAt(0) - '0') : (w.charAt(0) - '0') * 10 + (w.charAt(1) - '0');
                words[i] = ItemTags.roman(val).toLowerCase(Locale.ROOT);
                changed = true;
            }
        }
        return changed ? String.join(" ", words) : q;
    }

    static String normalize(String text) {
        if (text == null || text.isEmpty()) return "";
        String lower = fastLower(text);
        int len = lower.length();
        int start = 0;
        while (start < len && lower.charAt(start) <= ' ') start++;
        int end = len;
        while (end > start && lower.charAt(end - 1) <= ' ') end--;
        if (start == end) return "";
        StringBuilder out = null;
        boolean inSpace = false;
        for (int i = start; i < end; i++) {
            char c = lower.charAt(i);
            if (SkyblockUtils.isRegexSpace(c)) {
                if (!inSpace) {
                    if (c != ' ') {
                        if (out == null) {
                            out = new StringBuilder(end - start);
                            out.append(lower, start, i);
                        }
                        out.append(' ');
                    } else if (out != null) {
                        out.append(' ');
                    }
                    inSpace = true;
                } else if (out == null) {
                    out = new StringBuilder(end - start);
                    out.append(lower, start, i);
                }
            } else {
                inSpace = false;
                if (out != null) out.append(c);
            }
        }
        return out != null ? out.toString() : (start == 0 && end == len ? lower : lower.substring(start, end));
    }

    /** Where a word of the name starting with the token begins, or -1. */
    private static int wordStart(String name, String token) {
        int from = 0;
        while (from <= name.length()) {
            int at = name.indexOf(token, from);
            if (at < 0) return -1;
            if (at == 0 || !Character.isLetterOrDigit(name.charAt(at - 1))) return at;
            from = at + 1;
        }
        return -1;
    }

    /** Where each typed word starts a word of the name, in order along the name. */
    private static int[] tokenRanges(String name, String[] tokens) {
        int n = tokens.length;
        int[] starts = new int[n];
        int[] ends = new int[n];
        int count = 0;
        for (String token : tokens) {
            int at = wordStart(name, token);
            if (at >= 0) {
                // Insertion sort by start position (typically 1-4 tokens).
                int s = at;
                int e = at + token.length();
                int j = count;
                while (j > 0 && starts[j - 1] > s) {
                    starts[j] = starts[j - 1];
                    ends[j] = ends[j - 1];
                    j--;
                }
                starts[j] = s;
                ends[j] = e;
                count++;
            }
        }
        int[] tmp = new int[count * 2];
        int outLen = 0;
        int prevEnd = -1;
        for (int i = 0; i < count; i++) {
            if (starts[i] < prevEnd) continue;
            tmp[outLen++] = starts[i];
            tmp[outLen++] = ends[i];
            prevEnd = ends[i];
        }
        return outLen == tmp.length ? tmp : Arrays.copyOf(tmp, outLen);
    }

    /** The first letters of the first {@code count} words. */
    private static int[] initialRanges(String name, int count) {
        int[] tmp = new int[count * 2];
        int outLen = 0;
        boolean wordStart = true;
        for (int i = 0; i < name.length() && outLen < tmp.length; i++) {
            char c = name.charAt(i);
            if (Character.isLetterOrDigit(c)) {
                if (wordStart) {
                    tmp[outLen++] = i;
                    tmp[outLen++] = i + 1;
                }
                wordStart = false;
            } else if (c == ' ' || c == '-') {
                wordStart = true;
            }
        }
        return outLen == tmp.length ? tmp : Arrays.copyOf(tmp, outLen);
    }
}
