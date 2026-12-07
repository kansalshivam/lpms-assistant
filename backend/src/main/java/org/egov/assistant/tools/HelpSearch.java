package org.egov.assistant.tools;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Finds the entries of {@code knowledge/faq.md} that fit a question, by matching words. Nothing leaves this service to search. */
public class HelpSearch {

    public record Entry(String question, String answer) {}

    public record Found(boolean found, List<Entry> entries, String note) {}

    private static final int MOST = 5;
    /** Long words are compared by their start, so "renew" finds "renewal". */
    private static final int STEM = 5;
    private static final String NOTE = "General product help, not this account's setup. If a live tool says something different, "
        + "the live tool is right. Don't promise anything about future releases.";
    private static final String NOTHING = "The written help doesn't cover this.";
    /** Everyday words for what the help calls something else. */
    private static final Map<String, String> SAME_MEANING = Map.of("change", "edit", "changes", "edit", "modify", "edit",
        "update", "edit", "download", "issued", "downloads", "issued", "cost", "fee", "costs", "fee", "charges", "fee");
    private static final Set<String> IGNORED = Set.of("the", "and", "for", "are", "can", "does", "what", "when", "how",
        "who", "why", "with", "this", "that", "from", "have", "has", "will", "you", "your", "there", "any", "not", "but",
        "its", "than", "into", "per", "get", "was", "were", "had", "our", "out", "yes", "all", "one", "each", "own",
        "may", "need", "want", "make", "use", "same", "like", "after", "before", "able", "them", "they", "their");

    private final Knowledge knowledge;

    public HelpSearch(Knowledge knowledge) {
        this.knowledge = knowledge;
    }

    /** The best matching entries, best first; none when nothing really matches. */
    public Found search(String query) {
        record Scored(Entry entry, int score) {}
        Set<String> wanted = words(query);
        List<Entry> best = entries(knowledge.read("faq.md")).stream()
            .map(entry -> new Scored(entry, score(wanted, entry)))
            .filter(s -> s.score() >= 2)
            .sorted(Comparator.comparingInt(Scored::score).reversed())
            .limit(MOST)
            .map(Scored::entry)
            .toList();
        return new Found(!best.isEmpty(), best, best.isEmpty() ? NOTHING : NOTE);
    }

    /** Each "## question" heading and the text under it. */
    static List<Entry> entries(String faq) {
        List<Entry> entries = new ArrayList<>();
        for (String part : ("\n" + faq).split("\n## ")) {
            int end = part.indexOf('\n');
            if (end > 0 && !part.substring(end).isBlank()) {
                entries.add(new Entry(part.substring(0, end).strip(), part.substring(end).strip()));
            }
        }
        return entries;
    }

    /** A word in the question counts double: it says what the entry is about. */
    private static int score(Set<String> wanted, Entry entry) {
        Set<String> question = words(entry.question());
        Set<String> answer = words(entry.answer());
        return wanted.stream().mapToInt(word -> question.contains(word) ? 2 : answer.contains(word) ? 1 : 0).sum();
    }

    private static Set<String> words(String text) {
        Set<String> words = new HashSet<>();
        for (String word : text.toLowerCase(Locale.ROOT).replace("licence", "license").split("[^\\p{L}\\p{N}]+")) {
            if (word.length() > 2 && !IGNORED.contains(word)) {
                String same = SAME_MEANING.getOrDefault(word, word);
                words.add(same.length() > STEM ? same.substring(0, STEM) : same);
            }
        }
        return words;
    }
}
