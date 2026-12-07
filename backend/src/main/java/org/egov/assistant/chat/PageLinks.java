package org.egov.assistant.chat;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * "Open Users &amp; Access" links under an answer. A link is added for a console page the answer names. Its address comes
 * from LnP's own menu, never from Claude's words, so a link can't point to a page that doesn't exist.
 */
public final class PageLinks {

    public record Link(String name, String page) {}

    private static final int MOST = 2;
    /** A page inside the console: no web address, no "//", no dots. */
    private static final Pattern SAFE_PAGE = Pattern.compile("/[A-Za-z0-9_-]+(/[A-Za-z0-9_-]+)*");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private PageLinks() {}

    /** {@code consoleReads}: what find_in_console returned in this chat. */
    static List<Link> in(String answer, List<String> consoleReads) {
        TreeMap<Integer, Link> found = new TreeMap<>();
        for (String read : consoleReads) {
            JsonNode view = JSON.readTree(read);
            for (JsonNode section : view.path("menu")) {
                section.path("items").forEach(item -> add(found, answer, item, ""));
            }
            // A service's own page ("Food Licence · Configure") needs both the service and the button named.
            for (JsonNode card : view.path("serviceCards")) {
                String service = readable(card.path("service").asString(""));
                if (service.length() >= 3 && position(plain(answer), plain(service)) >= 0) {
                    card.path("buttons").forEach(button -> add(found, answer, button, service + " · "));
                }
            }
        }
        return found.values().stream().limit(MOST).toList();
    }

    private static void add(Map<Integer, Link> found, String answer, JsonNode item, String before) {
        String name = item.path("name").asString("").strip();
        String page = item.path("page").asString("");
        int at = name.length() < 3 ? -1 : position(answer, name);
        if (at >= 0 && SAFE_PAGE.matcher(page).matches() && found.values().stream().noneMatch(link -> link.page().equals(page))) {
            found.putIfAbsent(at, new Link(before + name, page));
        }
    }

    /** FOOD_LICENCE as "Food Licence"; a name already in words stays. */
    private static String readable(String service) {
        return service.matches("[A-Z0-9_]+") ? AnswerCheck.words(service) : service.strip();
    }

    /** Case and apostrophes don't count when matching a service ("Learner's Licence" is LEARNERS_LICENCE). */
    private static String plain(String text) {
        return text.toLowerCase(Locale.ROOT).replace("'", "").replace("’", "");
    }

    /** Where {@code name} first stands in {@code text} as whole words, or -1. */
    private static int position(String text, String name) {
        Matcher found = Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(name) + "(?![\\p{L}\\p{N}])").matcher(text);
        return found.find() ? found.start() : -1;
    }
}
