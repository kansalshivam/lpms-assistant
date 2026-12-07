package org.egov.assistant.api;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.egov.assistant.chat.ChatLock;
import org.egov.assistant.chat.ChatService;
import org.egov.assistant.chat.ChatStore;
import org.egov.assistant.login.Admin;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** API 1 and 2: start a chat, then ask questions in it. Described in {@code api/openapi.yaml}. */
@RestController
public class ChatController {

    public record Started(String id) {}

    public record Question(String text) {}

    private static final Logger log = LoggerFactory.getLogger(ChatController.class);
    private static final int MOST_CHARS = 4000;
    private static final long STREAM_TIMEOUT_MS = 240_000;

    private final ChatService chats;
    private final ChatStore store;
    private final int questionsPerMinute;
    private final Map<String, Deque<Instant>> recent = new ConcurrentHashMap<>();

    public ChatController(ChatService chats, ChatStore store, @Value("${assistant.questions-per-minute}") int questionsPerMinute) {
        this.chats = chats;
        this.store = store;
        this.questionsPerMinute = questionsPerMinute;
    }

    @PostMapping("/chats")
    @ResponseStatus(HttpStatus.CREATED)
    public Started start(@AuthenticationPrincipal Jwt token) {
        Admin admin = Admin.from(token);
        slowDown("start " + admin.id());
        return new Started(store.start(admin));
    }

    /** The answer is streamed: events {@code text} (the next words), then {@code done} (the whole answer) or {@code error}. */
    @PostMapping("/chats/{id}/messages")
    public ResponseEntity<SseEmitter> ask(@AuthenticationPrincipal Jwt token, @PathVariable String id, @RequestBody Question question) {
        Admin admin = Admin.from(token);
        if (!store.belongsTo(admin, id)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "There is no such chat.");
        }
        if (question.text() == null || question.text().isBlank() || question.text().length() > MOST_CHARS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Please write a message (up to 4,000 characters).");
        }
        slowDown("ask " + admin.id());
        ChatLock lock = ChatLock.take(store, id);
        if (lock == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The assistant is still answering your last message.");
        }
        SseEmitter panel = new SseEmitter(STREAM_TIMEOUT_MS);
        Thread.ofVirtual().name("answer").start(() -> {
            try (lock) {
                send(panel, "done", chats.answer(admin, id, question.text(), words -> send(panel, "text", Map.of("text", words))));
            }
            catch (RuntimeException e) {
                log.warn("An answer failed: {}", e.toString());
                send(panel, "error", Map.of("error", "Couldn't answer just now."));
            }
            panel.complete();
        });
        // Asks nginx to pass the words on as they come.
        return ResponseEntity.ok().contentType(MediaType.TEXT_EVENT_STREAM).header("X-Accel-Buffering", "no").body(panel);
    }

    private static void send(SseEmitter panel, String event, Object data) {
        try {
            panel.send(SseEmitter.event().name(event).data(data, MediaType.APPLICATION_JSON));
        }
        catch (IOException | IllegalStateException e) {
            log.debug("The page was closed; the answer is still saved.");
        }
    }

    private void slowDown(String who) {
        Instant now = Instant.now();
        Instant minuteAgo = now.minusSeconds(60);
        if (recent.size() > 10_000) {
            recent.values().removeIf(times -> {
                synchronized (times) {
                    return times.isEmpty() || times.peekLast().isBefore(minuteAgo);
                }
            });
        }
        Deque<Instant> times = recent.computeIfAbsent(who, w -> new ArrayDeque<>());
        synchronized (times) {
            while (!times.isEmpty() && times.peekFirst().isBefore(minuteAgo)) {
                times.pollFirst();
            }
            if (times.size() >= questionsPerMinute) {
                throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Too many messages in a short time. Please wait a minute.");
            }
            times.addLast(now);
        }
    }
}
