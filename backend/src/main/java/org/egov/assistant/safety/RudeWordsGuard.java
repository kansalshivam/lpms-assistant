package org.egov.assistant.safety;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * An abusive or sexually explicit message gets a polite warning. It is not sent to Claude and not saved.
 * The words are listed in {@code resources/guard}. They are matched whole, also when disguised ("f*ck", "sh1t").
 * Being annoyed ("this is ridiculous") is fine and gets a normal answer.
 */
public final class RudeWordsGuard {

    /** Why a message was held back. */
    public enum Category { ABUSIVE, EXPLICIT }

    /** What the person sees instead of an answer. */
    static final String ABUSIVE_REPLY = "⚠ Please keep the conversation respectful. I'm here to help with your licence "
        + "and this app, so tell me what you need and I'll help.";
    static final String EXPLICIT_REPLY = "⚠ I can't respond to that. I can only help with licences and this app, so tell "
        + "me what you need and I'll help.";

    /** One listed word: its normalised form, and whether endings are allowed. */
    private record Word(String text, boolean stem, Pattern pattern) {}

    private static final List<Word> ABUSIVE = load("abusive.txt");
    private static final List<Word> EXPLICIT = load("explicit.txt");
    /** Ordinary phrases holding a listed word ("shut up shop"): taken out before the lists are checked. */
    private static final List<Word> ALLOWED = load("allowed.txt");

    private RudeWordsGuard() {}

    public static Optional<Category> check(String said) {
        if (said == null || said.isBlank()) {
            return Optional.empty();
        }
        String text = normalise(said);
        for (Word allowed : ALLOWED) {
            text = allowed.pattern().matcher(text).replaceAll(" ");
        }
        if (found(EXPLICIT, text)) {
            return Optional.of(Category.EXPLICIT);
        }
        if (found(ABUSIVE, text)) {
            return Optional.of(Category.ABUSIVE);
        }
        return Optional.empty();
    }

    private static boolean found(List<Word> words, String text) {
        if (words.stream().anyMatch(w -> w.pattern().matcher(text).find())) {
            return true;
        }
        // "fuuck": a doubled letter, checked only against listed words with no double letter of their own, so "boobs"
        // can't turn "bobs" into a match.
        String undoubled = text.replaceAll("(\\p{L})\\1+", "$1");
        if (!undoubled.equals(text) && words.stream()
            .anyMatch(w -> !DOUBLE_LETTER.matcher(w.text()).find() && w.pattern().matcher(undoubled).find())) {
            return true;
        }
        // A word with letters hidden by stars ("f*ck", "b**ch"): each run of stars stands for one to three letters.
        for (String token : text.split("[^\\p{L}*]+")) {
            if (!token.contains("*") || token.replace("*", "").length() < 2) {
                continue;
            }
            Pattern masked = Pattern.compile(maskedPattern(token));
            // A listed stem with an ending ("f*cking" = fuck + ing): the ending is one of the plain letters closing the token.
            String tail = token.replaceAll("^.*\\*", "");
            for (Word w : words) {
                if (masked.matcher(w.text()).matches()) {
                    return true;
                }
                if (w.stem()) {
                    for (int k = 1; k <= tail.length(); k++) {
                        if (masked.matcher(w.text() + tail.substring(tail.length() - k)).matches()) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    /** "f*ck" as a pattern: letters as they are, each run of stars as one to three letters. */
    static String maskedPattern(String token) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < token.length(); i++) {
            char c = token.charAt(i);
            if (c == '*') {
                while (i + 1 < token.length() && token.charAt(i + 1) == '*') {
                    i++;
                }
                out.append("\\p{L}{1,3}");
            }
            else {
                out.append(Pattern.quote(String.valueOf(c)));
            }
        }
        return out.toString();
    }

    public static String reply(Category category) {
        return category == Category.EXPLICIT ? EXPLICIT_REPLY : ABUSIVE_REPLY;
    }

    private static final Pattern DOUBLE_LETTER = Pattern.compile("(\\p{L})\\1");
    /** Cyrillic and Greek letters that look like Latin ones ("fuсk" with a Cyrillic с). */
    private static final String LOOKALIKE_FROM = "аеорсухѕіјкмтвнοαερτνκιυ";
    private static final String LOOKALIKE_TO = "aeopcyxsijkmtbhoaeptvkiu";

    /**
     * Lower case; hidden characters (zero-width, soft hyphen) out; wide and styled letters (ｆ, 𝐟) made plain; accents off
     * Latin letters (Devanagari vowel signs stay, they are part of the word); look-alike Cyrillic and Greek letters made Latin;
     * stand-in characters undone only in words that also hold a letter (so a fee of 7175 stays a number); letters split by
     * spaces, dots, dashes or underscores joined again; # and % inside a word read as hidden letters, like *.
     */
    static String normalise(String said) {
        String s = said.replaceAll("\\p{Cf}", "");
        s = Normalizer.normalize(s, Normalizer.Form.NFKD).replaceAll("(?<=\\p{IsLatin})\\p{M}+", "");
        s = Normalizer.normalize(s, Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
        StringBuilder folded = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            int at = LOOKALIKE_FROM.indexOf(c);
            folded.append(at >= 0 ? LOOKALIKE_TO.charAt(at) : c);
        }
        s = Pattern.compile("\\S+").matcher(folded).replaceAll(m -> Matcher.quoteReplacement(undisguise(m.group())));
        // "f.u.c.k", "f u c k": single letters joined by . - _ or a space become one word
        s = s.replaceAll("(?<=(?<![\\p{L}\\p{N}])\\p{L})[._\\- ](?=\\p{L}(?![\\p{L}\\p{N}*#%]))", "");
        s = s.replaceAll("(?<=\\p{L})[#%](?=[\\p{L}*#%])|(?<=[\\p{L}*])[#%](?=\\p{L})", "*");
        // "fuuuuck": three or more of the same letter count as one
        s = s.replaceAll("(\\p{L})\\1{2,}", "$1");
        return s;
    }

    /** Digits and signs standing for letters, undone only in a word that also holds a letter ("sh1t", "a$$hole", "b!tch"). */
    private static String undisguise(String word) {
        if (word.chars().noneMatch(Character::isLetter)) {
            return word;
        }
        String w = word.replace('@', 'a').replace('0', 'o').replace('1', 'i').replace('3', 'e').replace('$', 's')
            .replace('4', 'a').replace('5', 's').replace('7', 't').replace('8', 'b');
        // "!" inside a word is a stand-in for i ("sh!t"); at the end it stays punctuation ("help!")
        return w.replaceAll("(?<=\\p{L})!(?=\\p{L})", "i");
    }

    private static List<Word> load(String file) {
        List<Word> patterns = new ArrayList<>();
        try (InputStream in = RudeWordsGuard.class.getResourceAsStream("/guard/" + file)) {
            if (in == null) {
                throw new IllegalStateException("Missing word list guard/" + file);
            }
            for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\\R")) {
                String w = line.strip();
                if (w.isEmpty() || w.startsWith("#")) {
                    continue;
                }
                // A trailing * allows endings ("fuck*" matches fucking, fucker); otherwise the word is matched whole.
                boolean stem = w.endsWith("*");
                String plain = normalise(stem ? w.substring(0, w.length() - 1) : w);
                if (plain.length() < 3) {
                    // e.g. "xxx" collapses to "x": a word that short would flag ordinary messages, so it can't be listed
                    throw new IllegalStateException("Word too short after normalising in guard/" + file + ": " + w);
                }
                patterns.add(new Word(plain, stem, Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(plain)
                    + (stem ? "\\p{L}*" : "") + "(?![\\p{L}\\p{N}])")));
            }
        }
        catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return List.copyOf(patterns);
    }
}
