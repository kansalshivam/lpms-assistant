package org.egov.assistant.safety;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.egov.assistant.tools.ConsoleReader;
import org.egov.assistant.tools.HelpSearch;
import org.egov.assistant.tools.ServiceList;
import org.egov.assistant.tools.ServiceSummary;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.node.StringNode;

/**
 * Keeps personal data from reaching Claude. Every question an admin types and everything a tool reads passes through here
 * first. It catches phone numbers, email addresses, ID numbers, passwords and names after words like "my name is". A name
 * with no such clue can still get through, so Claude is also told never to ask for personal details.
 */
public final class PersonalDataGuard {

    /** Fields that hold personal data or free text about a person, removed from tool results wherever they appear. */
    private static final Set<String> PERSONAL_FIELDS = Set.of("mobilenumber", "mobile", "phone", "phonenumber", "email",
        "emailid", "address", "addresses", "addresslines", "partydetails", "holder", "applicant", "applicants",
        "applicantid", "applicantids", "individualid", "individualids", "institutionids", "dateofbirth", "dob",
        "fathername", "mothername", "givenname", "familyname", "fullname", "officercomment", "comment", "comments",
        "declaration", "certificatedetail", "filestoreid", "applicantname", "ownername", "holdername", "representativename",
        "street", "streetname", "houseno", "pincode", "postalcode", "documentname");

    /**
     * A tool result keeps only the field names our own tools write (the fields of their records). Anything else, such as a
     * field LnP adds tomorrow, is dropped. Inside a map (job names to counts) the keys are setup, not people, so they stay.
     */
    static final Set<String> ALLOWED_FIELDS;
    private static final Set<String> MAP_FIELDS;
    private static final Set<String> WRAPPER_FIELDS = Set.of("note", "found", "entries", "error", "message");

    static {
        Set<String> allowed = new HashSet<>(WRAPPER_FIELDS);
        Set<String> maps = new HashSet<>();
        for (Class<?> owner : List.<Class<?>>of(ServiceList.class, ServiceSummary.class,
                HelpSearch.class, ConsoleReader.class)) {
            collect(owner, allowed, maps, new HashSet<>());
        }
        ALLOWED_FIELDS = Set.copyOf(allowed);
        MAP_FIELDS = Set.copyOf(maps);
    }

    private static void collect(Class<?> type, Set<String> allowed, Set<String> maps, Set<Class<?>> seen) {
        if (type == null || !seen.add(type) || !type.getName().startsWith("org.egov.assistant")) {
            return;
        }
        if (type.isRecord()) {
            for (RecordComponent c : type.getRecordComponents()) {
                allowed.add(c.getName().toLowerCase(Locale.ROOT));
                if (Map.class.isAssignableFrom(c.getType())) {
                    maps.add(c.getName().toLowerCase(Locale.ROOT));
                }
                collect(c.getType(), allowed, maps, seen);
                if (c.getGenericType() instanceof ParameterizedType p) {
                    for (Type arg : p.getActualTypeArguments()) {
                        if (arg instanceof Class<?> k) {
                            collect(k, allowed, maps, seen);
                        }
                    }
                }
            }
        }
        for (Class<?> inner : type.getDeclaredClasses()) {
            collect(inner, allowed, maps, seen);
        }
    }

    private static final Pattern UUID = Pattern.compile(
        "(?i)\\b[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\b");
    private static final Pattern EMAIL = Pattern.compile("[\\w.+-]+@[\\w-]+(\\.[\\w-]+)+");
    private static final Pattern PAN = Pattern.compile("\\b[A-Z]{5}[0-9]{4}[A-Z]\\b");
    /** Runs of digits with spaces, dots or hyphens: counted, so dates and application numbers stay. */
    private static final Pattern NUMBER_RUN = Pattern.compile("(?<![\\w-])\\+?\\p{Nd}[\\p{Nd}\\s().-]{7,18}\\p{Nd}(?![\\w-])");
    private static final int MIN_DIGITS = 9;
    /**
     * In what people type, ten digits in a row whatever is around them ("ph9876543210", "mob-9876543210"). Application numbers have
     * eight at most (FOOD-20261030-3). Not for tool results, where form keys hold long numbers (field-179325196628357).
     */
    private static final Pattern TYPED_LONG_NUMBER = Pattern.compile("\\p{Nd}{10,}");
    /** Passport, voter ID and driving licence shapes: a few letters then many digits. Only in what people type. */
    private static final Pattern ID_STYLE = Pattern.compile("(?i)\\b[A-Z]{1,3}\\d{6,}[A-Z]?\\b");
    /** Words that announce a name; what follows goes. Catches some names, not all (see the class note). */
    private static final Pattern NAME_CUE = Pattern.compile("(?iu)(my name is|i am called|name\\s*[:=])\\s+[\\p{L}'’.-]+(\\s+[\\p{L}'’.-]+)?"
        + "|(मेरा नाम)\\s+\\S+(\\s+\\S+)?");
    private static final Pattern TITLE_CUE = Pattern.compile("(?u)\\b((?i:mr|mrs|ms|dr|shri|smt|sri)\\.?)\\s+\\p{Lu}[\\p{L}'’-]*(\\s+\\p{Lu}[\\p{L}'’-]*){0,2}");
    /** A person named by what they are: "the citizen Asha Verma", "applicant named Ravi". Capitals only, so "the applicant details" stays. */
    private static final Pattern ROLE_CUE = Pattern.compile("(?u)\\b((?i:citizen|applicant|owner|holder|customer|person|named|called)"
        + "(?:\\s+(?i:named|called))?)\\s+\\p{Lu}[\\p{L}'’-]*(\\s+\\p{Lu}[\\p{L}'’-]*){0,2}");
    /** More words that announce a name, in the panel's languages; what follows goes, whatever its case. */
    private static final Pattern NAME_CUE_MORE = Pattern.compile("(?iu)(my name'?s|my name’s|je m['’]appelle|meu nome [ée]|me chamo"
        + "|mi nombre es|me llamo)\\s+[\\p{L}'’.-]+(\\s+[\\p{L}'’.-]+)?");
    /** "I am Asha Verma", "I'm Ravi", "naam Asha Verma hai": only capitalised words, so "I am waiting" stays. */
    private static final Pattern NAME_CUE_CAPS = Pattern.compile("(?u)(?<![\\p{L}\\p{N}])((?i:i am|i'm|i’m|myself|naam|je suis))"
        + "\\s+\\p{Lu}\\p{Ll}[\\p{L}'’]*(\\s+\\p{Lu}\\p{Ll}[\\p{L}'’]*){0,2}");
    /** Email addresses written to dodge the pattern ("asha at gmail dot com", "asha [at] gmail [dot] com", "asha @ gmail.com"),
     *  and payment handles with no dot ("asha@okhdfc"). Only in what people type. */
    private static final Pattern TYPED_HANDLE = Pattern.compile("(?iu)\\p{L}[\\w.+-]*\\s*(?:@|\\[at]|\\(at\\)|\\{at})\\s*[\\w-]+"
        + "(?:\\s*(?:\\.|\\[dot]|\\(dot\\)|\\{dot})\\s*[\\w-]+)*"
        + "|\\b[\\w.+-]+\\s+at\\s+[\\w-]+\\s+dot\\s+[a-z]{2,}(?:\\s+dot\\s+[a-z]{2,})?\\b");
    /** PAN typed in lower case. */
    private static final Pattern TYPED_PAN = Pattern.compile("(?i)\\b[a-z]{5}\\d{4}[a-z]\\b");
    /** Phone and ID numbers split by / , or _ ("98765/43210"); a list written with ", " is left alone. */
    private static final Pattern TYPED_SPLIT_NUMBER = Pattern.compile("(?<![\\w-])\\+?\\p{Nd}[\\p{Nd}\\s()./_,-]{7,22}\\p{Nd}(?![\\w-])");
    /** A number given as an identity document's ("my id is 12345678", "aadhaar 1234 5678"): short ID numbers have no shape to spot. */
    private static final Pattern ID_CUE = Pattern.compile("(?iu)(?<![\\p{L}\\p{N}])(?<!application |record |service |request )"
        + "(id|id no\\.?|id number|identity(?: card)?(?: number| no\\.?)?|national id(?: number)?|bi|nuit|aadhaa?r(?: number| no\\.?)?"
        + "|voter id|passport(?: number| no\\.?)?|dl|driving licen[cs]e(?: number| no\\.?)?)"
        + "(?:\\s+(?:is|was)|\\s*[:#=-])?\\s*(\\p{Nd}[\\p{Nd} -]{4,}\\p{Nd})(?![\\p{L}\\p{N}])");
    /** "the code is 482913": a bare code of 4 to 8 digits, likely a one-time code. */
    private static final Pattern CODE_DIGITS = Pattern.compile("(?iu)(?<![\\p{L}\\p{N}])(code)(?:\\s+(?:is|was)|\\s*[:=])?\\s*"
        + "(\\p{Nd}{4,8})(?![\\p{L}\\p{N}-])");
    /** A date of birth. */
    private static final Pattern BIRTH_DATE = Pattern.compile("(?iu)(?<![\\p{L}\\p{N}])(dob|d\\.o\\.b\\.?|date of birth|born on|birth ?date)"
        + "(?:\\s+is|\\s*[:-])?\\s*(\\p{Nd}{1,4}[/. -][\\p{Nd}\\p{L}]{1,9}[/. -]\\p{Nd}{2,4})");
    private static final String NAME_REMOVED = "[name removed]";
    /**
     * A one-time code or password typed into the chat: the word for it, then a value of at least 4 characters with a digit. "what is the
     * password policy" and "OTP 3 times failed" stay; application numbers stay too.
     */
    private static final Pattern SECRET_CUE = Pattern.compile("(?iu)(?<![\\p{L}\\p{N}])(otp|one[- ]?time (?:password|code|pin)|verification code|pass ?code|password"
        + "|passwd|pwd|pin|ओटीपी|पासवर्ड|mot de passe|contraseña|senha)"
        + "(?:\\s+(?:code|number|is|was|est|es|है)|\\s*[:=])*\\s*(?=\\S*\\p{Nd})(\\S{4,})");
    /** Application numbers such as FOOD-20261030-3 or TL-2026-2: they identify a record, not a person. */
    private static final Pattern APPLICATION_NUMBER = Pattern.compile("^[A-Z][A-Z_]*-\\d[\\d-]*[.,;!?]?$");
    /** A password said outright, with or without a digit. */
    private static final Pattern OWN_PASSWORD = Pattern.compile("(?iu)(?<![\\p{L}\\p{N}])(my (?:password|passcode))\\s*(?:is|was|:|=)\\s*\\S+");
    private static final String SECRET_REMOVED = "[code removed]";
    private static final int SHORTEST_NAME_PART = 3;

    private static final ObjectMapper JSON = JsonMapper.builder().build();

    /** A text with phone numbers, email addresses and ID-style numbers masked, and whether anything was. */
    public record Masked(String text, boolean changed) {}

    private PersonalDataGuard() {
    }

    public static Masked mask(String text) {
        if (text == null || text.isEmpty()) {
            return new Masked(text, false);
        }
        // Protect record IDs (UUIDs), which tools and pages use and which identify no one by themselves.
        List<String> kept = new ArrayList<>();
        Matcher ids = UUID.matcher(text);
        StringBuilder protectedText = new StringBuilder();
        while (ids.find()) {
            kept.add(ids.group());
            ids.appendReplacement(protectedText, "\u0001" + (kept.size() - 1) + "\u0002");
        }
        ids.appendTail(protectedText);

        String out = EMAIL.matcher(protectedText).replaceAll("[email removed]");
        out = PAN.matcher(out).replaceAll("[ID number removed]");
        Matcher numbers = NUMBER_RUN.matcher(out);
        StringBuilder masked = new StringBuilder();
        while (numbers.find()) {
            long digits = numbers.group().chars().filter(Character::isDigit).count();
            numbers.appendReplacement(masked, Matcher.quoteReplacement(digits >= MIN_DIGITS ? "[number removed]" : numbers.group()));
        }
        numbers.appendTail(masked);

        String result = masked.toString();
        for (int i = 0; i < kept.size(); i++) {
            result = result.replace("\u0001" + i + "\u0002", kept.get(i));
        }
        return new Masked(result, !result.equals(text));
    }

    /**
     * What a person types, ready for Claude: everything {@link #mask(String)} removes, the
     * admin's own name, names after words like "my name is" or
     * "Mrs", and ID-style codes. A name given with no such clue can still get through.
     */
    public static Masked maskTyped(String text, Collection<String> knownNames) {
        if (text == null || text.isEmpty()) {
            return new Masked(text, false);
        }
        String out = withoutNames(text, knownNames);
        out = NAME_CUE.matcher(out).replaceAll(m -> Matcher.quoteReplacement(
            (m.group(1) != null ? m.group(1) : m.group(3)) + " " + NAME_REMOVED));
        out = SECRET_CUE.matcher(out).replaceAll(m -> Matcher.quoteReplacement(APPLICATION_NUMBER.matcher(m.group(2)).matches()
            ? m.group() : m.group(1) + " " + SECRET_REMOVED));
        out = OWN_PASSWORD.matcher(out).replaceAll(m -> Matcher.quoteReplacement(m.group(1) + " " + SECRET_REMOVED));
        out = NAME_CUE_MORE.matcher(out).replaceAll(m -> Matcher.quoteReplacement(m.group(1) + " " + NAME_REMOVED));
        out = NAME_CUE_CAPS.matcher(out).replaceAll(m -> Matcher.quoteReplacement(m.group(1) + " " + NAME_REMOVED));
        out = TYPED_HANDLE.matcher(out).replaceAll(m -> UUID.matcher(m.group()).find() ? Matcher.quoteReplacement(m.group())
            : "[email removed]");
        out = TYPED_PAN.matcher(out).replaceAll("[ID number removed]");
        out = BIRTH_DATE.matcher(out).replaceAll(m -> Matcher.quoteReplacement(m.group(1) + " [date removed]"));
        out = ID_CUE.matcher(out).replaceAll(m -> Matcher.quoteReplacement(m.group(1) + " [ID number removed]"));
        out = CODE_DIGITS.matcher(out).replaceAll(m -> Matcher.quoteReplacement(m.group(1) + " " + SECRET_REMOVED));
        Matcher split = TYPED_SPLIT_NUMBER.matcher(out);
        StringBuilder unsplit = new StringBuilder();
        while (split.find()) {
            String run = split.group();
            long digits = run.chars().filter(Character::isDigit).count();
            boolean personal = digits >= MIN_DIGITS && !run.contains(", ");
            split.appendReplacement(unsplit, Matcher.quoteReplacement(personal ? "[number removed]" : run));
        }
        split.appendTail(unsplit);
        out = unsplit.toString();
        out = TITLE_CUE.matcher(out).replaceAll(m -> Matcher.quoteReplacement(m.group(1) + " " + NAME_REMOVED));
        out = ROLE_CUE.matcher(out).replaceAll(m -> Matcher.quoteReplacement(m.group(1) + " " + NAME_REMOVED));
        // Record ids can be typed or pasted and identify nobody, so these two leave them alone.
        out = outsideRecordIds(ID_STYLE, out, "[ID number removed]");
        out = mask(out).text();
        out = outsideRecordIds(TYPED_LONG_NUMBER, out, "[number removed]");
        return new Masked(out, !out.equals(text));
    }

    private static String outsideRecordIds(Pattern pattern, String text, String replacement) {
        List<int[]> ids = new ArrayList<>();
        Matcher record = UUID.matcher(text);
        while (record.find()) {
            ids.add(new int[] {record.start(), record.end()});
        }
        return pattern.matcher(text).replaceAll(m -> ids.stream().anyMatch(r -> m.start() >= r[0] && m.end() <= r[1])
            ? Matcher.quoteReplacement(m.group()) : Matcher.quoteReplacement(replacement));
    }

    /** Whole names first, then their parts, so "Asha Verma" and a later "Verma" both go. */
    private static String withoutNames(String text, Collection<String> names) {
        if (names == null || names.isEmpty()) {
            return text;
        }
        Set<String> wanted = new TreeSet<>(Comparator.comparingInt(String::length).reversed().thenComparing(s -> s));
        for (String name : names) {
            if (name == null || name.isBlank()) {
                continue;
            }
            wanted.add(name.strip());
            for (String part : name.strip().split("\\s+")) {
                if (part.length() >= SHORTEST_NAME_PART) {
                    wanted.add(part);
                }
            }
        }
        String out = text;
        for (String name : wanted) {
            out = Pattern.compile("(?iu)(?<![\\p{L}\\p{N}])" + Pattern.quote(name) + "(?![\\p{L}\\p{N}])")
                .matcher(out).replaceAll(NAME_REMOVED);
        }
        return out;
    }

    /** A tool's result ready for Claude: personal fields removed and the rest masked. Non-JSON text is masked as text. */
    public static String cleanToolResult(String text) {
        if (text == null || text.isBlank()) {
            return text;
        }
        String trimmed = text.stripLeading();
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            try {
                return JSON.writeValueAsString(clean(JSON.readTree(text)));
            }
            catch (JacksonException e) {
                // Looks like a record but can't be read, so its personal fields can't be taken out: nothing goes.
                return "The tool's answer couldn't be read.";
            }
        }
        return mask(text).text();
    }

    private static JsonNode clean(JsonNode node) {
        return clean(node, false);
    }

    /** {@code anyKeys}: inside a map-typed field, where the keys are setup names (roles, for example), not field names. */
    private static JsonNode clean(JsonNode node, boolean anyKeys) {
        if (node.isObject()) {
            ObjectNode out = JSON.createObjectNode();
            for (Map.Entry<String, JsonNode> e : node.properties()) {
                String key = e.getKey().toLowerCase(Locale.ROOT);
                if (!anyKeys && !ALLOWED_FIELDS.contains(key)) {
                    continue;
                }
                if (!PERSONAL_FIELDS.contains(key)) {
                    out.set(e.getKey(), clean(e.getValue(), MAP_FIELDS.contains(key)));
                }
            }
            return out;
        }
        if (node.isArray()) {
            ArrayNode out = JSON.createArrayNode();
            node.values().forEach(v -> out.add(clean(v, anyKeys)));
            return out;
        }
        return node.isString() ? StringNode.valueOf(mask(node.asString()).text()) : node;
    }
}
