package org.egov.assistant.chat;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Pattern;

import org.egov.assistant.login.Admin;
import org.egov.assistant.mail.TeamMail;
import org.egov.assistant.safety.NumberStandIns;
import org.egov.assistant.safety.PersonalDataGuard;
import org.egov.assistant.safety.RudeWordsGuard;
import org.egov.assistant.tools.AdminTools;
import org.egov.assistant.tools.Knowledge;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Answers one question:
 * <ol>
 * <li>take personal details out of it;</li>
 * <li>send it to Claude with the rules and the four tools;</li>
 * <li>run the tools Claude asks for, with the admin's own login, and give it what they found;</li>
 * <li>check the answer and send it to the panel.</li>
 * </ol>
 */
@Service
public class ChatService {

    /**
     * @param links                  "Open ..." links to console pages named in the answer
     * @param offerTeam              true: show "Send to the team" under the answer
     * @param personalDetailsRemoved true: something personal was taken out of the question
     */
    public record Answer(String text, List<PageLinks.Link> links, boolean offerTeam, boolean personalDetailsRemoved) {

        Answer(String text) {
            this(text, List.of(), false, false);
        }
    }

    /** One line of a chat as the admin saw it. {@code from}: "Admin" or "Assistant". */
    public record Line(String from, String text) {}

    private static final int MOST_ROUNDS = 8;
    private static final Duration NO_NEW_ROUND_AFTER = Duration.ofSeconds(45);
    private static final int MOST_HISTORY_CHARS = 200_000;

    private static final String LIMIT_REACHED = "The assistant has reached this account's limit for today. Please try again tomorrow.";
    private static final String REFUSED = "⚠ I can't help with that. I can help with setting up and running your licences and permits.";
    private static final String NO_WORDS = "I couldn't answer that. Please try asking in another way.";
    private static final String NOT_FINISHED = "I couldn't finish that just now. Please try asking in a simpler way.";
    private static final String CUT_OFF = "\n\nThat answer was cut short. Please ask for the part you need.";
    private static final String ANSWER_NOW = "[Please reply to the person now, in words, using what you have read.]";

    /** rules-team.md: Claude ends an answer with this line to offer the team. The admin never sees it. */
    private static final Pattern OFFER_TEAM = Pattern.compile("[ \\t]*\\[offer:\\s*team\\][ \\t.]*", Pattern.CASE_INSENSITIVE);
    /** rules.md: Claude notes what it read in two closing lines. They stay in the saved chat; the admin never sees them. */
    private static final Pattern NOTES = Pattern.compile("(?im)^\\s*\\**\\s*(based on|not looked at)\\s*\\**\\s*:.*$");

    private final ClaudeClient claude;
    private final AdminTools tools;
    private final ChatStore store;
    private final Knowledge knowledge;
    private final TeamMail team;
    private final long dailyTokenLimit;
    private final JsonMapper json = JsonMapper.builder().build();

    public ChatService(ClaudeClient claude, AdminTools tools, ChatStore store, Knowledge knowledge, TeamMail team,
            @Value("${assistant.daily-token-limit}") long dailyTokenLimit) {
        this.claude = claude;
        this.tools = tools;
        this.store = store;
        this.knowledge = knowledge;
        this.team = team;
        this.dailyTokenLimit = dailyTokenLimit;
    }

    /** {@code onText} gets the words as they are written; the finished answer is returned. */
    public Answer answer(Admin admin, String chat, String question, Consumer<String> onText) {
        // Abusive or explicit words: a polite warning. Nothing is saved or sent to Claude.
        var rude = RudeWordsGuard.check(question);
        if (rude.isPresent()) {
            return new Answer(RudeWordsGuard.reply(rude.get()));
        }
        if (dailyTokenLimit > 0 && store.tokensToday(admin.account()) >= dailyTokenLimit) {
            return new Answer(LIMIT_REACHED);
        }
        NumberStandIns numbers = new NumberStandIns(store.numbers(chat), (standIn, number) -> store.addNumber(chat, standIn, number));
        PersonalDataGuard.Masked masked = PersonalDataGuard.maskTyped(question, admin.names());
        String asked = message("user", List.of(Map.of("type", "text", "text", numbers.hide(masked.text()))));

        List<String> history = new ArrayList<>(store.messages(chat));
        closeOpenToolCalls(chat, history);
        history.add(asked);
        store.add(chat, asked);

        AnswerCheck check = new AnswerCheck(onText, numbers::show);
        history.stream().filter(m -> m.contains("\"tool_result\"")).forEach(check::know);
        check.know(asked);

        String rules = knowledge.read("rules.md") + (team.on() ? "\n" + knowledge.read("rules-team.md") : "");
        List<String> consoleReads = consoleReads(history);
        boolean askAgain = false;
        Instant started = Instant.now();
        for (int round = 0; round <= MOST_ROUNDS; round++) {
            if (round > 0 && Instant.now().isAfter(started.plus(NO_NEW_ROUND_AFTER))) {
                break;
            }
            List<String> sending = new ArrayList<>(latest(history));
            if (askAgain) {
                sending.add(message("user", List.of(Map.of("type", "text", "text", ANSWER_NOW))));
            }
            ClaudeClient.Reply reply = claude.ask(rules, sending, tools.all(), check);
            check.finish();
            store.addTokens(admin.account(), reply);

            if (reply.toolCalls().isEmpty() && shown(reply.text()).isBlank()) {
                // An empty reply is never saved. Claude is asked once more, unless it refused.
                if ("refusal".equals(reply.stopReason())) {
                    return new Answer(REFUSED);
                }
                if (askAgain) {
                    return new Answer(NO_WORDS);
                }
                askAgain = true;
                continue;
            }
            askAgain = false;
            history.add(reply.message());
            store.add(chat, reply.message());

            if (reply.toolCalls().isEmpty()) {
                String text = check.check(shown(reply.text()));
                boolean offer = team.on() && OFFER_TEAM.matcher(reply.text()).find() && !text.startsWith("⚠");
                return new Answer("max_tokens".equals(reply.stopReason()) ? text + CUT_OFF : text,
                    PageLinks.in(text, consoleReads), offer, masked.changed());
            }
            if (round < MOST_ROUNDS) {
                String results = runTools(admin, reply.toolCalls(), numbers, check, consoleReads);
                history.add(results);
                store.add(chat, results);
            }
        }
        return new Answer(NOT_FINISHED);
    }

    /** What find_in_console returned earlier in this chat: Claude may answer from it without looking again. */
    private List<String> consoleReads(List<String> history) {
        List<String> reads = new ArrayList<>();
        for (String message : history) {
            json.readTree(message).path("content").forEach(block -> {
                String found = block.path("content").asString("");
                if (found.startsWith("{") && found.contains("\"serviceCards\"")) {
                    reads.add(found);
                }
            });
        }
        return reads;
    }

    private String runTools(Admin admin, List<ClaudeClient.ToolCall> calls, NumberStandIns numbers, AnswerCheck check,
            List<String> consoleReads) {
        List<Map<String, Object>> results = new ArrayList<>();
        for (ClaudeClient.ToolCall call : calls) {
            AdminTools.Result result;
            try {
                result = tools.run(admin, call.tool(), numbers.show(call.input()));
            }
            catch (RuntimeException e) {
                result = new AdminTools.Result("The tool failed.", true);
            }
            String found = numbers.hide(PersonalDataGuard.cleanToolResult(result.text()));
            if (!result.error()) {
                check.knowTool(found);
                if (AdminTools.FIND_IN_CONSOLE.equals(call.tool())) {
                    consoleReads.add(result.text());
                }
            }
            results.add(toolResult(call.id(), found, result.error()));
        }
        return message("user", results);
    }

    /** The chat as the admin saw it, for the mail to the team. */
    public List<Line> lines(String chat) {
        NumberStandIns numbers = new NumberStandIns(store.numbers(chat), (standIn, number) -> { });
        List<Line> lines = new ArrayList<>();
        for (String saved : store.messages(chat)) {
            JsonNode message = json.readTree(saved);
            StringBuilder text = new StringBuilder();
            message.path("content").forEach(block -> text.append(block.path("text").asString("")));
            String words = numbers.show(shown(text.toString()));
            if (!words.isBlank()) {
                lines.add(new Line("user".equals(message.path("role").asString("")) ? "Admin" : "Assistant", words));
            }
        }
        return lines;
    }

    /** Claude's words without the closing lines meant for us. */
    private static String shown(String text) {
        return NOTES.matcher(OFFER_TEAM.matcher(text).replaceAll("")).replaceAll("").strip();
    }

    /** Claude refuses a chat that ends in an unanswered look-up (an answer that was stopped midway), so it is answered here. */
    private void closeOpenToolCalls(String chat, List<String> history) {
        if (history.isEmpty()) {
            return;
        }
        JsonNode last = json.readTree(history.getLast());
        List<Map<String, Object>> results = new ArrayList<>();
        if ("assistant".equals(last.path("role").asString(""))) {
            last.path("content").forEach(block -> {
                if ("tool_use".equals(block.path("type").asString(""))) {
                    results.add(toolResult(block.path("id").asString(""), "This wasn't run.", true));
                }
            });
        }
        if (!results.isEmpty()) {
            String closed = message("user", results);
            history.add(closed);
            store.add(chat, closed);
        }
    }

    /** The latest part of a long chat, starting at something the admin said. */
    static List<String> latest(List<String> history) {
        int start = history.size();
        long size = 0;
        for (int i = history.size() - 1; i >= 0; i--) {
            size += history.get(i).length();
            if (size > MOST_HISTORY_CHARS && start < history.size()) {
                break;
            }
            if (history.get(i).contains("\"role\":\"user\"") && !history.get(i).contains("\"tool_result\"")) {
                start = i;
            }
        }
        return history.subList(start, history.size());
    }

    private static Map<String, Object> toolResult(String id, String content, boolean error) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("type", "tool_result");
        result.put("tool_use_id", id);
        result.put("content", content);
        result.put("is_error", error);
        return result;
    }

    private String message(String role, List<Map<String, Object>> content) {
        return json.writeValueAsString(Map.of("role", role, "content", content));
    }
}
