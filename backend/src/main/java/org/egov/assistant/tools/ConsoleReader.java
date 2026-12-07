package org.egov.assistant.tools;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.egov.assistant.lnp.LnpClient;
import org.egov.assistant.lnp.LnpException;
import org.egov.assistant.login.Admin;

import tools.jackson.databind.JsonNode;

/**
 * Where things are in the admin console, read live from LnP, so the assistant names the real menus and buttons.
 * <ul>
 * <li>Which menu pages and service cards this admin sees: LnP's menu service ({@code ui-access-control}).</li>
 * <li>What each of them is called on screen: LnP's screen text service ({@code localization}).</li>
 * </ul>
 * A part that can't be read is left out and named in {@code notLookedAt}.
 */
public class ConsoleReader {

    /** One section of the side menu and the pages under it, in the console's own order. */
    public record MenuSection(String section, List<MenuItem> items) {}

    /** One page in the menu: its name on screen and its address in the console. */
    public record MenuItem(String name, String page) {}

    /** One service card on the dashboard and the buttons on it, each with the page it opens. */
    public record ServiceCard(String service, List<MenuItem> buttons) {}

    /** What the tool returns. */
    public record ConsoleView(String language, List<MenuSection> menu, List<ServiceCard> serviceCards,
            List<String> screenWords, List<String> notLookedAt) {}

    /** Enough exact words for one question; LnP has about 1,250. */
    static final int MOST_WORDS = 25;

    /** The screen text changes rarely, so it is kept for ten minutes. */
    private static final Duration KEEP = Duration.ofMinutes(10);
    private static final int MOST_ACCOUNTS_KEPT = 200;

    private final LnpClient lnp;
    private final String locale;
    private final Map<String, Cached> labels = new ConcurrentHashMap<>();

    private record Cached(Map<String, String> byCode, Instant at) {}

    public ConsoleReader(LnpClient lnp, String locale) {
        this.lnp = lnp;
        this.locale = locale;
    }

    /** {@code words}: English keywords for what the admin is looking for; may be empty. */
    public ConsoleView read(Admin admin, String words) {
        List<String> notLooked = new ArrayList<>();
        Map<String, String> byCode = labels(admin, notLooked);
        List<MenuSection> menu = new ArrayList<>();
        List<ServiceCard> cards = new ArrayList<>();
        JsonNode surface = null;
        try {
            surface = lnp.readMenu(admin);
        }
        catch (LnpException e) {
            notLooked.add("the console's menus (they couldn't be read just now)");
        }
        if (surface != null) {
            for (JsonNode section : surface.path("menuTree")) {
                List<MenuItem> items = new ArrayList<>();
                for (JsonNode item : section.path("children")) {
                    String page = item.path("navigation").path("path").asString(null);
                    items.add(new MenuItem(name(item.path("labelCode").asString(""), byCode), page));
                }
                if (section.path("children").isEmpty() && section.path("navigable").asBoolean(false)) {
                    items.add(new MenuItem(name(section.path("labelCode").asString(""), byCode),
                        section.path("navigation").path("path").asString(null)));
                }
                menu.add(new MenuSection(name(section.path("labelCode").asString(""), byCode), items));
            }
            for (JsonNode group : surface.path("cards")) {
                List<JsonNode> list = new ArrayList<>();
                group.path("children").forEach(list::add);
                if (list.isEmpty()) {
                    list.add(group);
                }
                for (JsonNode card : list) {
                    List<MenuItem> buttons = new ArrayList<>();
                    card.path("actions").forEach(a -> buttons.add(new MenuItem(name(a.path("labelCode").asString(""), byCode),
                        a.path("navigation").path("path").asString(null))));
                    if (!buttons.isEmpty() || !"CARD_GROUP".equals(card.path("type").asString(""))) {
                        cards.add(new ServiceCard(name(card.path("labelCode").asString(""), byCode), buttons));
                    }
                }
            }
        }
        if (byCode.isEmpty() && !notLooked.isEmpty()) {
            notLooked.add("the exact words on the console's screens");
        }
        return new ConsoleView(locale, menu, cards, matching(byCode, words), notLooked);
    }

    /** The label for a code; the code itself, made readable, when there is none. */
    static String name(String code, Map<String, String> byCode) {
        String text = byCode.get(code);
        if (text != null && !text.isBlank()) {
            return text.strip();
        }
        if (!code.matches("[A-Z0-9_]+")) {
            return code.strip();
        }
        if (code.startsWith("LPMS_ADM_SERVICE_")) {
            // A service card with no label of its own: its service code, as list_services gives it.
            return code.substring("LPMS_ADM_SERVICE_".length());
        }
        String plain = code.replaceFirst("^LPMS_ADM_(NAV_(SECTION_)?)?", "").replace('_', ' ').toLowerCase(Locale.ROOT).strip();
        return plain.isEmpty() ? "" : Character.toUpperCase(plain.charAt(0)) + plain.substring(1);
    }

    /** The screen words that contain every keyword's stem, shortest first: buttons and tab names before sentences. */
    static List<String> matching(Map<String, String> byCode, String words) {
        if (words == null || words.isBlank() || byCode.isEmpty()) {
            return List.of();
        }
        List<String> stems = new ArrayList<>();
        for (String w : words.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) {
            if (w.length() >= 3 && !IGNORED.contains(w)) {
                stems.add(w.length() > 5 ? w.substring(0, 5) : w);
            }
        }
        if (stems.isEmpty()) {
            return List.of();
        }
        Set<String> found = new LinkedHashSet<>();
        byCode.values().stream()
            .map(String::strip)
            .filter(t -> !t.isEmpty() && t.length() <= 120)
            .filter(t -> stems.stream().allMatch(s -> t.toLowerCase(Locale.ROOT).contains(s)))
            .sorted(Comparator.comparingInt(String::length).thenComparing(t -> t))
            .forEach(found::add);
        if (found.isEmpty() && stems.size() > 1) {
            byCode.values().stream().map(String::strip)
                .filter(t -> !t.isEmpty() && t.length() <= 60)
                .filter(t -> stems.stream().anyMatch(s -> t.toLowerCase(Locale.ROOT).contains(s)))
                .sorted(Comparator.comparingInt(String::length).thenComparing(t -> t))
                .forEach(found::add);
        }
        // Text with a fill-in ("Go Live: {{name}}") is left out, or answers would copy the placeholder.
        return found.stream().filter(t -> !t.contains("{{")).limit(MOST_WORDS).toList();
    }

    private static final Set<String> IGNORED = Set.of("the", "and", "for", "how", "where", "what", "can", "does", "with",
        "this", "that", "into", "from", "find", "console", "admin", "screen", "page", "button");

    private Map<String, String> labels(Admin admin, List<String> notLooked) {
        String module = admin.account() + ".admin.portal";
        Cached cached = labels.get(module);
        if (cached != null && cached.at().plus(KEEP).isAfter(Instant.now())) {
            return cached.byCode();
        }
        try {
            JsonNode answer = lnp.get(admin, "/localization/v3/messages", Map.of(), Map.of("module", module, "locale", locale));
            Map<String, String> byCode = new LinkedHashMap<>();
            for (JsonNode m : answer.path("messages")) {
                String code = m.path("code").asString(null);
                String message = m.path("message").asString(null);
                if (code != null && message != null) {
                    byCode.put(code, message);
                }
            }
            if (!byCode.isEmpty()) {
                if (labels.size() >= MOST_ACCOUNTS_KEPT) {
                    labels.clear();
                }
                labels.put(module, new Cached(Map.copyOf(byCode), Instant.now()));
            }
            else {
                notLooked.add("the exact words on the console's screens (this account has none stored)");
            }
            return byCode;
        }
        catch (LnpException e) {
            notLooked.add("the exact words on the console's screens (they couldn't be read just now)");
            return Map.of();
        }
    }
}
