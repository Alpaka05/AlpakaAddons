package net.alpaka.addons.features.market;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import net.alpaka.addons.AlpakaAddons;
import net.alpaka.addons.utils.ModVersion;

import java.io.EOFException;
import java.io.IOException;
import java.io.StringReader;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * An item's price history from SkyCofl (sky.coflnet.com), for the graph on a product's or an
 * auction's page.
 *
 * The Bazaar's history gives the instant buy and sell price over time, the Auction House's the
 * average and the lowest sale. Requests run in the background and are kept for a few minutes, so
 * flipping between pages and ranges costs nothing after the first look; they are also held to a
 * modest rate, well inside what SkyCofl allows. Only asked for while Network Features is on. A
 * request names the item and nothing about the player.
 */
public final class PriceHistory {
    private PriceHistory() {}

    private static final String BASE = "https://sky.coflnet.com/api";

    /** How far back the graph goes. */
    public enum Range {
        DAY("1D", "Day"), WEEK("1W", "Week"), MONTH("1M", "Month"), ALL("All", "All Time");

        public final String chip;
        public final String label;

        Range(String chip, String label) {
            this.chip = chip;
            this.label = label;
        }

        private static final Range[] VALUES = values();

        /** The names the config's choice shows. */
        public static final String[] LABELS = {"Day", "Week", "Month", "All Time"};

        public static Range of(int index) {
            return VALUES[Math.max(0, Math.min(VALUES.length - 1, index))];
        }
    }

    /**
     * One moment of the history. For the Bazaar {@code first} is the instant buy price and
     * {@code second} the sell price; for the Auction House the average and the lowest sale, with the
     * highest sale and the number of sales too. A value that was not there is NaN.
     */
    public record Point(long timeMs, double first, double second, double high, double volume) {
        public Point(long timeMs, double first, double second) {
            this(timeMs, first, second, Double.NaN, Double.NaN);
        }
    }

    public enum State { LOADING, READY, EMPTY, FAILED }

    /** What there is to show right now; the points of an older answer while a newer one loads. */
    public record Result(State state, List<Point> points) {}

    private static final class Entry {
        volatile State state = State.LOADING;
        volatile List<Point> points = List.of();
        volatile long fetchedAt = 0L;
        volatile long retryAt = 0L;
        volatile boolean fetching = false;
        volatile boolean everAnswered = false;
    }

    private static final Map<String, Entry> CACHE = new ConcurrentHashMap<>();

    private static boolean isHistoryDue(Entry entry, Range range, long now) {
        return !entry.everAnswered
                ? now >= entry.retryAt
                : entry.state == State.FAILED ? now >= entry.retryAt : now - entry.fetchedAt > freshFor(range);
    }

    private static HttpClient client;

    private static synchronized HttpClient client() {
        if (client == null) client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        return client;
    }

    /**
     * The history for this item and range, asking SkyCofl in the background if it is not known yet
     * or has gone stale. Never waits.
     */
    public static Result get(MarketKind kind, String tag, Range range) {
        String key = kind + "|" + tag + "|" + range;
        long now = System.currentTimeMillis();
        Entry entry = CACHE.get(key);
        if (entry != null && (entry.fetching || !isHistoryDue(entry, range, now))) {
            return new Result(entry.state, entry.points);
        }
        boolean[] reserved = { false };
        entry = CACHE.compute(key, (k, existing) -> {
            Entry e = existing != null ? existing : new Entry();
            if (!e.fetching && isHistoryDue(e, range, now) && RateLimit.take(now)) {
                e.fetching = true;
                reserved[0] = true;
            }
            return e;
        });
        if (reserved[0]) fetch(entry, url(kind, tag, range, now), kind);
        return new Result(entry.state, entry.points);
    }

    /** Asks again right away for a history that failed, on the player's click. */
    public static void retry(MarketKind kind, String tag, Range range) {
        Entry entry = CACHE.get(kind + "|" + tag + "|" + range);
        if (entry != null && entry.state == State.FAILED) entry.retryAt = 0L;
    }

    /** How long an answer is shown before it is asked for again: prices move faster than a month does. */
    private static long freshFor(Range range) {
        return range == Range.DAY ? 5 * 60_000L : 15 * 60_000L;
    }

    private static void fetch(Entry entry, String url, MarketKind kind) {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(15))
                .header("User-Agent", "AlpakaAddons/" + ModVersion.mod())
                .GET()
                .build();
        client().sendAsync(request, HttpResponse.BodyHandlers.ofString()).orTimeout(60, java.util.concurrent.TimeUnit.SECONDS).whenComplete((response, error) -> {
            try {
                long now = System.currentTimeMillis();
                if (error != null || response == null) {
                    fail(entry, now, error != null ? error.toString() : "no response", url);
                    return;
                }
                int status = response.statusCode();
                if (status == 404 || status == 400) {
                    // An item SkyCofl does not track: nothing to show, nothing to retry soon.
                    answer(entry, List.of(), now);
                    return;
                }
                if (status != 200) {
                    fail(entry, now, "HTTP " + status, url);
                    return;
                }
                List<Point> points = kind == MarketKind.BAZAAR ? parseBazaar(response.body()) : parseAuction(response.body());
                answer(entry, points, now);
            } catch (RuntimeException e) {
                fail(entry, System.currentTimeMillis(), e.toString(), url);
            } finally {
                entry.fetching = false;
            }
        });
    }

    private static void answer(Entry entry, List<Point> points, long now) {
        entry.points = points;
        entry.state = points.isEmpty() ? State.EMPTY : State.READY;
        entry.fetchedAt = now;
        entry.everAnswered = true;
    }

    private static void fail(Entry entry, long now, String why, String url) {
        AlpakaAddons.LOGGER.warn("Could not load the price history from {} ({})", url, why);
        // An older answer stays on screen; only without one does the graph say it failed.
        if (!entry.everAnswered) entry.state = State.FAILED;
        else entry.fetchedAt = now;
        entry.retryAt = now + 60_000L;
    }

    // ---- Requests -------------------------------------------------------------------------------

    /** The hour the request starts from, so a month asked for twice in an hour is the same request. */
    private static final DateTimeFormatter HOUR = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:00:00");

    static String url(MarketKind kind, String tag, Range range, long nowMs) {
        String t = URLEncoder.encode(tag, StandardCharsets.UTF_8);
        if (kind == MarketKind.BAZAAR) {
            return switch (range) {
                case DAY -> BASE + "/bazaar/" + t + "/history/day";
                case WEEK -> BASE + "/bazaar/" + t + "/history/week";
                case MONTH -> {
                    LocalDateTime end = LocalDateTime.ofInstant(Instant.ofEpochMilli(nowMs), ZoneOffset.UTC).truncatedTo(ChronoUnit.HOURS);
                    yield BASE + "/bazaar/" + t + "/history?start=" + HOUR.format(end.minusDays(30)) + "&end=" + HOUR.format(end);
                }
                case ALL -> BASE + "/bazaar/" + t + "/history";
            };
        }
        return BASE + "/item/price/" + t + "/history/" + switch (range) {
            case DAY -> "day";
            case WEEK -> "week";
            case MONTH -> "month";
            case ALL -> "full";
        };
    }

    /** The page on SkyCofl's site that the graph's data comes from, for its attribution link. */
    public static String pageUrl(String tag) {
        return "https://sky.coflnet.com/item/" + encodeTag(tag);
    }

    // ---- Answers --------------------------------------------------------------------------------

    private interface PointObjectReader {
        Point read(JsonReader reader) throws IOException;
    }

    /**
     * Streams a top-level JSON array of point objects with the same strictness and trailing-token
     * rules as {@link JsonParser#parseString(String)}, sorted oldest first.
     */
    private static List<Point> parsePointArray(String json, PointObjectReader objectReader) {
        List<Point> points = new ArrayList<>();
        try (JsonReader reader = new JsonReader(new StringReader(json))) {
            Strictness originalStrictness = reader.getStrictness();
            if (originalStrictness == Strictness.LEGACY_STRICT) {
                reader.setStrictness(Strictness.LENIENT);
            }
            JsonToken root;
            try {
                root = reader.peek();
            } catch (EOFException e) {
                return points;
            }
            if (root == JsonToken.NULL) {
                reader.nextNull();
                return points;
            }
            if (root != JsonToken.BEGIN_ARRAY) {
                reader.skipValue();
                reader.setStrictness(originalStrictness);
                if (reader.peek() != JsonToken.END_DOCUMENT) {
                    throw new JsonSyntaxException("Did not consume the entire document.");
                }
                return points;
            }
            reader.beginArray();
            while (reader.hasNext()) {
                if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                    reader.skipValue();
                    continue;
                }
                Point point = objectReader.read(reader);
                if (point != null) points.add(point);
            }
            reader.endArray();
            reader.setStrictness(originalStrictness);
            if (reader.peek() != JsonToken.END_DOCUMENT) {
                throw new JsonSyntaxException("Did not consume the entire document.");
            }
        } catch (IOException | IllegalStateException | NumberFormatException e) {
            throw new JsonSyntaxException(e);
        }
        points.sort(Comparator.comparingLong(Point::timeMs));
        return points;
    }

    /** The Bazaar's history: the buy and sell price at each moment, oldest first. */
    static List<Point> parseBazaar(String json) {
        return parsePointArray(json, reader -> {
            long time = -1L;
            double buy = Double.NaN;
            double sell = Double.NaN;
            reader.beginObject();
            while (reader.hasNext()) {
                String name = reader.nextName();
                switch (name) {
                    case "timestamp" -> time = readTime(reader);
                    case "buy" -> buy = readPositiveNumber(reader);
                    case "sell" -> sell = readPositiveNumber(reader);
                    default -> reader.skipValue();
                }
            }
            reader.endObject();
            if (time < 0 || (Double.isNaN(buy) && Double.isNaN(sell))) return null;
            return new Point(time, buy, sell);
        });
    }

    /** The Auction House's history: the average and the lowest sale at each moment, oldest first. */
    static List<Point> parseAuction(String json) {
        return parsePointArray(json, reader -> {
            long time = -1L;
            double avg = Double.NaN;
            double min = Double.NaN;
            double max = Double.NaN;
            double volume = Double.NaN;
            reader.beginObject();
            while (reader.hasNext()) {
                String name = reader.nextName();
                switch (name) {
                    case "time" -> time = readTime(reader);
                    case "avg" -> avg = readPositiveNumber(reader);
                    case "min" -> min = readPositiveNumber(reader);
                    case "max" -> max = readPositiveNumber(reader);
                    case "volume" -> {
                        if (reader.peek() == JsonToken.NUMBER) {
                            volume = Math.max(0, reader.nextDouble());
                        } else {
                            reader.skipValue();
                            volume = Double.NaN;
                        }
                    }
                    default -> reader.skipValue();
                }
            }
            reader.endObject();
            if (time < 0 || Double.isNaN(avg)) return null;
            return new Point(time, avg, min, max, volume);
        });
    }

    private static double readPositiveNumber(JsonReader reader) throws IOException {
        if (reader.peek() != JsonToken.NUMBER) {
            reader.skipValue();
            return Double.NaN;
        }
        double v = reader.nextDouble();
        return v > 0 && Double.isFinite(v) ? v : Double.NaN;
    }

    private static long readTime(JsonReader reader) throws IOException {
        if (reader.peek() != JsonToken.STRING) {
            reader.skipValue();
            return -1L;
        }
        return parseTimestamp(reader.nextString());
    }

    /** A positive price, or NaN for a missing, zero or broken one - no orders, no sales. */
    private static double number(JsonObject o, String key) {
        JsonElement e = o.get(key);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) return Double.NaN;
        double v = e.getAsDouble();
        return v > 0 && Double.isFinite(v) ? v : Double.NaN;
    }

    /** SkyCofl's times are UTC, mostly written without a zone. */
    static long parseTimestamp(String text) {
        long fast = parseFastIsoUtc(text);
        if (fast != Long.MIN_VALUE) return fast;
        boolean zoned = hasZoneSuffix(text);
        if (zoned) {
            try {
                return OffsetDateTime.parse(text).toInstant().toEpochMilli();
            } catch (RuntimeException ignored) {
            }
            try {
                return LocalDateTime.parse(text).toInstant(ZoneOffset.UTC).toEpochMilli();
            } catch (RuntimeException ignored) {
                return -1;
            }
        }
        try {
            return LocalDateTime.parse(text).toInstant(ZoneOffset.UTC).toEpochMilli();
        } catch (RuntimeException ignored) {
        }
        try {
            return OffsetDateTime.parse(text).toInstant().toEpochMilli();
        } catch (RuntimeException ignored) {
            return -1;
        }
    }

    /**
     * Fast zero-allocation parser for ISO-8601 UTC timestamps of the form
     * {@code YYYY-MM-DDTHH:MM:SS[.fff...][Z]} (SkyCofl's standard format).
     * Returns {@link Long#MIN_VALUE} to fall back to {@code java.time} on any non-standard input.
     */
    private static long parseFastIsoUtc(String s) {
        int len = s.length();
        if (len < 19) return Long.MIN_VALUE;
        if (s.charAt(4) != '-' || s.charAt(7) != '-' || s.charAt(13) != ':' || s.charAt(16) != ':') {
            return Long.MIN_VALUE;
        }
        char sep = s.charAt(10);
        if (sep != 'T' && sep != 't') return Long.MIN_VALUE;
        int year = digits4(s, 0);
        int month = digits2(s, 5);
        int day = digits2(s, 8);
        int hour = digits2(s, 11);
        int minute = digits2(s, 14);
        int second = digits2(s, 17);
        if (year < 1970 || month < 1 || month > 12 || day < 1 || day > daysInMonth(year, month)
                || hour < 0 || hour > 23 || minute < 0 || minute > 59 || second < 0 || second > 59) {
            return Long.MIN_VALUE;
        }
        int idx = 19;
        int millis = 0;
        if (idx < len && s.charAt(idx) == '.') {
            idx++;
            int fracStart = idx;
            int scale = 100;
            while (idx < len) {
                char c = s.charAt(idx);
                if (c < '0' || c > '9') break;
                if (scale > 0) {
                    millis += (c - '0') * scale;
                    scale /= 10;
                }
                idx++;
            }
            if (idx == fracStart || idx - fracStart > 9) return Long.MIN_VALUE;
        }
        if (idx < len) {
            char z = s.charAt(idx);
            if ((z != 'Z' && z != 'z') || idx + 1 != len) return Long.MIN_VALUE;
        }
        long epochDays = daysFromCivil(year, month, day);
        return ((epochDays * 86_400L + hour * 3600L + minute * 60L + second) * 1000L) + millis;
    }

    private static int digits2(String s, int i) {
        int a = s.charAt(i) - '0';
        int b = s.charAt(i + 1) - '0';
        return (a | b) < 0 || a > 9 || b > 9 ? -1 : a * 10 + b;
    }

    private static int digits4(String s, int i) {
        int hi = digits2(s, i);
        int lo = digits2(s, i + 2);
        return (hi | lo) < 0 ? -1 : hi * 100 + lo;
    }

    private static int daysInMonth(int y, int m) {
        return switch (m) {
            case 2 -> ((y & 3) == 0 && (y % 100 != 0 || y % 400 == 0)) ? 29 : 28;
            case 4, 6, 9, 11 -> 30;
            default -> 31;
        };
    }

    /** Proleptic Gregorian days since 1970-01-01 (Howard Hinnant's algorithm). */
    private static long daysFromCivil(int y, int m, int d) {
        long yr = m <= 2 ? y - 1 : y;
        long era = (yr >= 0 ? yr : yr - 399) / 400;
        long yoe = yr - era * 400;
        long doy = (153 * (m + (m > 2 ? -3 : 9)) + 2) / 5 + d - 1;
        long doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
        return era * 146097 + doe - 719468;
    }

    private static boolean hasZoneSuffix(String text) {
        int len = text.length();
        if (len == 0) return false;
        char last = text.charAt(len - 1);
        if (last == 'Z' || last == 'z') return true;
        int t = text.indexOf('T');
        if (t < 0) t = text.indexOf('t');
        if (t < 0) return false;
        for (int i = t + 1; i < len; i++) {
            char c = text.charAt(i);
            if (c == '+' || c == '-') return true;
        }
        return false;
    }

    /** Fast URL encoding: SkyBlock tags are almost always pure safe ASCII (no allocation). */
    private static String encodeTag(String tag) {
        for (int i = 0; i < tag.length(); i++) {
            char c = tag.charAt(i);
            boolean safe = (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')
                    || (c >= '0' && c <= '9') || c == '_' || c == '-' || c == '.';
            if (!safe) return URLEncoder.encode(tag, StandardCharsets.UTF_8);
        }
        return tag;
    }

    // ---- The Auction House's summary -----------------------------------------------------------

    /**
     * What SkyCofl says about an item on the Auction House right now: the median and most common
     * sale and the sales a day over the last two days, and the lowest BIN listed. A value it does not
     * know is NaN.
     */
    public record Summary(State state, double median, double mode, double salesPerDay, double lowestBin) {}

    private static final class ObjectEntry {
        volatile State state = State.LOADING;
        volatile JsonObject body = null;
        volatile long fetchedAt = 0L;
        volatile long retryAt = 0L;
        volatile boolean fetching = false;
    }

    private static final Map<String, ObjectEntry> OBJECTS = new ConcurrentHashMap<>();
    private static final long SUMMARY_FRESH_MS = 5 * 60_000L;

    /** The summary for an auctioned item, asked for in the background like the history. Never waits. */
    public static Summary summary(String tag) {
        String t = encodeTag(tag);
        ObjectEntry prices = object(BASE + "/item/price/" + t);
        ObjectEntry current = object(BASE + "/item/price/" + t + "/current");
        State state = prices.state == State.READY || current.state == State.READY ? State.READY
                : prices.state == State.LOADING || current.state == State.LOADING ? State.LOADING
                : prices.state;
        return summaryOf(state, prices.body, current.body);
    }

    static Summary summaryOf(State state, JsonObject prices, JsonObject current) {
        double median = prices == null ? Double.NaN : number(prices, "median");
        double mode = prices == null ? Double.NaN : number(prices, "mode");
        double volume = prices == null ? Double.NaN : number(prices, "volume");
        // "buy" is what buying one costs now: the lowest BIN.
        double lowest = current == null ? Double.NaN : number(current, "buy");
        return new Summary(state, median, mode, volume, lowest);
    }

    private static boolean isObjectDue(ObjectEntry entry, long now) {
        return entry.state == State.READY ? now - entry.fetchedAt > SUMMARY_FRESH_MS : now >= entry.retryAt;
    }

    private static ObjectEntry object(String url) {
        long now = System.currentTimeMillis();
        ObjectEntry entry = OBJECTS.get(url);
        if (entry != null && (entry.fetching || !isObjectDue(entry, now))) {
            return entry;
        }
        boolean[] reserved = { false };
        entry = OBJECTS.compute(url, (k, existing) -> {
            ObjectEntry e = existing != null ? existing : new ObjectEntry();
            if (!e.fetching && isObjectDue(e, now) && RateLimit.take(now)) {
                e.fetching = true;
                reserved[0] = true;
            }
            return e;
        });
        if (reserved[0]) fetchObject(entry, url);
        return entry;
    }

    private static void fetchObject(ObjectEntry entry, String url) {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(15))
                .header("User-Agent", "AlpakaAddons/" + ModVersion.mod())
                .GET()
                .build();
        client().sendAsync(request, HttpResponse.BodyHandlers.ofString()).orTimeout(60, java.util.concurrent.TimeUnit.SECONDS).whenComplete((response, error) -> {
            long now = System.currentTimeMillis();
            try {
                if (error == null && response != null && response.statusCode() == 200) {
                    JsonElement root = JsonParser.parseString(response.body());
                    entry.body = root.isJsonObject() ? root.getAsJsonObject() : null;
                    entry.state = entry.body == null ? State.EMPTY : State.READY;
                    entry.fetchedAt = now;
                } else if (response != null && (response.statusCode() == 404 || response.statusCode() == 400)) {
                    entry.state = State.EMPTY;
                    entry.retryAt = now + SUMMARY_FRESH_MS;
                } else {
                    AlpakaAddons.LOGGER.warn("Could not load the item's prices from {} ({})", url,
                            error != null ? error.toString() : response == null ? "no response" : "HTTP " + response.statusCode());
                    if (entry.body == null) entry.state = State.FAILED;
                    entry.retryAt = now + 60_000L;
                }
            } catch (RuntimeException e) {
                if (entry.body == null) entry.state = State.FAILED;
                entry.retryAt = now + 60_000L;
            } finally {
                entry.fetching = false;
            }
        });
    }

    /** At most 20 requests a minute, whatever the player clicks: SkyCofl allows far more. */
    private static final class RateLimit {
        private static final int PER_MINUTE = 20;
        private static final ArrayDeque<Long> SENT = new ArrayDeque<>();

        static synchronized boolean take(long now) {
            while (!SENT.isEmpty() && now - SENT.peekFirst() > 60_000L) SENT.pollFirst();
            if (SENT.size() >= PER_MINUTE) return false;
            SENT.addLast(now);
            return true;
        }
    }
}
