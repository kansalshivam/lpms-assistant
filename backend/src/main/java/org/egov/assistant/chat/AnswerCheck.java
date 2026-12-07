package org.egov.assistant.chat;

import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Checks Claude's words before the admin sees them:
 * <ul>
 * <li>a number must come from what was looked up (or the question); otherwise that sentence is replaced by a note;</li>
 * <li>codes become names: FOOD_LICENCE is shown as "Food Licence".</li>
 * </ul>
 * Words go out as they arrive, except a sentence with a number in it, which waits until it is complete and checked.
 */
final class AnswerCheck implements Consumer<String> {

    /** FOOD_LICENCE, PENDING_PAYMENT. Not inside a link or an id. */
    private static final Pattern CODE = Pattern.compile("(?<![/=\\w-])`?([A-Z][A-Z0-9]*(?:_[A-Z0-9]+)+)`?(?![/\\w-])");
    private static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final Consumer<String> out;
    private final UnaryOperator<String> showNumbers;
    private final Set<BigDecimal> known = new HashSet<>();
    private final Map<String, String> names = new LinkedHashMap<>();
    private final StringBuilder held = new StringBuilder();

    /** {@code showNumbers} turns stand-ins (ref-1) back into the application numbers the admin typed. */
    AnswerCheck(Consumer<String> out, UnaryOperator<String> showNumbers) {
        this.out = out;
        this.showNumbers = showNumbers;
    }

    /** Numbers in this text may be used in the answer. */
    void know(String text) {
        known.addAll(figures(text));
    }

    /** The same for what a tool found, and the names it gives for codes. */
    void knowTool(String result) {
        know(result);
        try {
            learnNames(JSON.readTree(result));
        }
        catch (JacksonException e) {
            // Plain words, with no codes to learn.
        }
    }

    private void learnNames(JsonNode node) {
        String code = node.path("code").asString(node.path("service").asString(""));
        String name = node.path("name").asString("");
        if (code.matches("[A-Z][A-Z0-9]*(_[A-Z0-9]+)*") && !name.isBlank()) {
            names.put(code, name);
        }
        node.values().forEach(this::learnNames);
    }

    /** A whole text, checked. */
    String check(String text) {
        return showNumbers.apply(checked(plain(text, names), known));
    }

    /** The next words from Claude. */
    @Override
    public void accept(String words) {
        held.append(words);
        int end = held.length();
        while (end > 0 && !Character.isWhitespace(held.charAt(end - 1))) {
            end--;
        }
        if (end == 0) {
            return;
        }
        String ready = held.substring(0, end);
        int boundary = lastSentenceEnd(ready);
        String partial = ready.substring(boundary);
        String send = check(ready.substring(0, boundary));
        int sent = boundary;
        if (!DIGIT.matcher(REF_TOKEN.matcher(partial).replaceAll("")).find()) {
            send += showNumbers.apply(plain(partial, names));
            sent = end;
        }
        if (!send.isEmpty()) {
            out.accept(send);
        }
        held.delete(0, sent);
    }

    /** Claude has stopped: what is still held is complete. */
    void finish() {
        if (!held.isEmpty()) {
            out.accept(check(held.toString()));
            held.setLength(0);
        }
    }

    static final String UNCHECKED = "(A figure in this sentence couldn't be matched to what I read, so I left it out. Please check it "
        + "on the screen.)";
    private static final Pattern DIGIT = Pattern.compile("\\p{Nd}");
    private static final Pattern REF_TOKEN = Pattern.compile("(?i)\\bref-\\d+\\b");
    /** A figure: digits, maybe with grouping or a decimal mark ("3,500", "1.250", "12.5", "1,25,000"), in any script's digits. */
    private static final Pattern FIGURE = Pattern.compile("(?<![\\p{L}\\p{Nd}])\\p{Nd}(?:[.,\\u00A0\\u202F]?\\p{Nd})*(?![\\p{L}\\p{Nd}])");
    private static final Pattern LIST_MARKER = Pattern.compile("(?m)^\\s*\\p{Nd}{1,2}[.)]\\s");
    private static final Pattern SENTENCE_END = Pattern.compile("(?<=[.!?\\u0964])\\s+|\\n");
    /** Small whole numbers are ordinary words ("two documents", "step 3"), not figures that could harm. */
    private static final int SMALL = 12;

    /** Each sentence whose figures all come from the tools stays; any other is replaced by a plain note. */
    static String checked(String text, Set<BigDecimal> known) {
        if (text == null || text.isEmpty() || !DIGIT.matcher(text).find()) {
            return text;
        }
        StringBuilder out = new StringBuilder();
        Matcher m = SENTENCE_END.matcher(text);
        int at = 0;
        while (m.find()) {
            out.append(sentence(text.substring(at, m.start()), known)).append(m.group());
            at = m.end();
        }
        out.append(sentence(text.substring(at), known));
        return out.toString();
    }

    private static String sentence(String s, Set<BigDecimal> known) {
        String scanned = LIST_MARKER.matcher(REF_TOKEN.matcher(s).replaceAll("")).replaceAll(" ");
        Matcher f = FIGURE.matcher(scanned);
        while (f.find()) {
            List<BigDecimal> readings = readings(f.group());
            boolean small = readings.stream().anyMatch(v -> v.scale() <= 0 && v.compareTo(BigDecimal.valueOf(SMALL)) <= 0);
            if (!small && readings.stream().noneMatch(known::contains)) {
                int indent = s.length() - s.stripLeading().length();
                return s.substring(0, indent) + UNCHECKED;
            }
        }
        return s;
    }

    private static final Pattern ISO_TIME = Pattern.compile("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}(:\\d{2}(\\.\\d+)?)?(Z|[+-]\\d{2}:?\\d{2})?");
    /** A time as LnP writes it as a number: seconds or milliseconds since 1970, in 2001 to 2286. */
    private static final Pattern EPOCH = Pattern.compile("(?<![\\d.])(\\d{10})(?:\\.\\d+|\\d{3})?(?![\\d])");

    /** All figures in a text, each in every way it could be read, with the parts of every time it holds. */
    static Set<BigDecimal> figures(String text) {
        Set<BigDecimal> out = new HashSet<>();
        if (text == null) {
            return out;
        }
        Matcher f = FIGURE.matcher(REF_TOKEN.matcher(text).replaceAll(""));
        while (f.find()) {
            out.addAll(readings(f.group()));
        }
        Matcher iso = ISO_TIME.matcher(text);
        while (iso.find()) {
            try {
                String t = iso.group();
                Instant at = iso.group(3) == null ? LocalDateTime.parse(t).toInstant(ZoneOffset.UTC)
                    : OffsetDateTime.parse(t.replaceAll("([+-]\\d{2})(\\d{2})$", "$1:$2")).toInstant();
                timeParts(at, out);
            }
            catch (DateTimeException e) {
                // Not a time after all: its digits were counted above.
            }
        }
        Matcher epoch = EPOCH.matcher(text);
        while (epoch.find()) {
            timeParts(Instant.ofEpochSecond(Long.parseLong(epoch.group(1))), out);
        }
        return out;
    }

    private static void timeParts(Instant at, Set<BigDecimal> out) {
        for (ZoneId z : List.of(ZoneOffset.UTC, ZONE)) {
            ZonedDateTime d = at.atZone(z);
            for (int part : new int[] {d.getYear(), d.getMonthValue(), d.getDayOfMonth(), d.getHour(), d.getMinute(), d.getSecond(),
                    d.getHour() % 12 == 0 ? 12 : d.getHour() % 12}) {
                out.add(same(BigDecimal.valueOf(part)));
            }
        }
    }

    /** "1.250" could be one thousand two hundred and fifty, or one and a quarter: both readings, so a figure in any format matches. */
    static List<BigDecimal> readings(String figure) {
        StringBuilder ascii = new StringBuilder();
        for (char c : figure.toCharArray()) {
            ascii.append(Character.isDigit(c) ? Character.forDigit(Character.digit(c, 10), 10) : c);
        }
        String plain = ascii.toString().replaceAll("[\\u00A0\\u202F]", "");
        List<BigDecimal> out = new ArrayList<>();
        out.add(same(new BigDecimal(plain.replaceAll("[.,]", ""))));
        int mark = Math.max(plain.lastIndexOf('.'), plain.lastIndexOf(','));
        if (mark > 0 && mark < plain.length() - 1) {
            String decimal = plain.substring(0, mark).replaceAll("[.,]", "") + "." + plain.substring(mark + 1);
            out.add(same(new BigDecimal(decimal)));
        }
        return out;
    }

    /** One form for one value, so 30, 30.0 and 3E+1 are the same figure. */
    private static BigDecimal same(BigDecimal value) {
        BigDecimal stripped = value.stripTrailingZeros();
        return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
    }

    private static int lastSentenceEnd(String text) {
        int last = 0;
        Matcher m = SENTENCE_END.matcher(text);
        while (m.find()) {
            last = m.end();
        }
        return last;
    }

    /** Codes as the account's own names where a tool gave one, otherwise in plain words. */
    static String plain(String text, Map<String, String> names) {
        return text == null ? null : CODE.matcher(text).replaceAll(m -> {
            String code = m.group(1);
            return Matcher.quoteReplacement(names.getOrDefault(code, words(code)));
        });
    }

    /** FOOD_LICENCE as "Food Licence". */
    static String words(String code) {
        StringBuilder out = new StringBuilder();
        for (String part : code.split("_")) {
            if (!part.isEmpty()) {
                out.append(out.isEmpty() ? "" : " ").append(part.charAt(0)).append(part.substring(1).toLowerCase(Locale.ROOT));
            }
        }
        return out.toString();
    }
}
