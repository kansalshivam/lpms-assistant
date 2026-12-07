package org.egov.assistant.safety;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Application and licence numbers point to a person, so Claude never sees them: it gets a stand-in such as {@code ref-3}.
 * The same number keeps the same stand-in within a chat, and the admin only ever sees the real number.
 */
public final class NumberStandIns {

    /** FOOD-20261030-3 or TL-2026-2. Service codes such as FOOD_LICENCE, dates and form keys don't match. */
    static final Pattern NUMBER = Pattern.compile("(?<![\\p{L}\\p{N}_-])[A-Z][A-Z0-9_]*(?:-[A-Za-z]+)*-\\d[\\d-]*\\d(?![\\p{L}\\p{N}_])"
        + "|(?<![\\p{L}\\p{N}_-])[A-Z][A-Z0-9_]*-\\d(?![\\p{L}\\p{N}_-])");
    static final Pattern UUID = Pattern.compile("(?i)(?<![0-9a-f-])[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}(?![0-9a-f-])");
    static final Pattern REF = Pattern.compile("(?i)\\bref-(\\d+)\\b");

    /** Where new stand-ins are kept, so a later message in the same conversation uses the same ones. */
    @FunctionalInterface
    public interface Saver {
        void save(String ref, String value);
    }

    private final Map<String, String> byValue = new LinkedHashMap<>();
    private final Map<String, String> byRef = new LinkedHashMap<>();
    private final Saver saver;

    public NumberStandIns(Map<String, String> known, Saver saver) {
        known.forEach((ref, value) -> {
            byRef.put(ref.toLowerCase(Locale.ROOT), value);
            byValue.put(value, ref.toLowerCase(Locale.ROOT));
        });
        this.saver = saver;
    }

    /** Text as Claude may see it: every number and record ID replaced by its stand-in. */
    public String hide(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String out = UUID.matcher(text).replaceAll(m -> Matcher.quoteReplacement(refFor(m.group())));
        return NUMBER.matcher(out).replaceAll(m -> Matcher.quoteReplacement(refFor(m.group())));
    }

    /** Text as people see it, or as a tool needs it: stand-ins back to the real numbers. Unknown stand-ins stay as written. */
    public String show(String text) {
        if (text == null || text.isEmpty() || byRef.isEmpty()) {
            return text;
        }
        return REF.matcher(text).replaceAll(m -> Matcher.quoteReplacement(
            byRef.getOrDefault("ref-" + m.group(1), m.group())));
    }

    /** A tool call's input with stand-ins turned back into real numbers, so the tool reads the right application. */
    public Map<String, Object> show(Map<String, Object> input) {
        if (input == null || byRef.isEmpty()) {
            return input;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        input.forEach((k, v) -> out.put(k, v instanceof String s ? show(s) : v));
        return out;
    }

    private String refFor(String value) {
        String known = byValue.get(value);
        if (known != null) {
            return known;
        }
        String ref = "ref-" + (byRef.size() + 1);
        byRef.put(ref, value);
        byValue.put(value, ref);
        saver.save(ref, value);
        return ref;
    }
}
