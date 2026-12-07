package org.egov.assistant.api;

import java.util.List;

import jakarta.mail.MessagingException;

import org.egov.assistant.chat.ChatService;
import org.egov.assistant.chat.ChatStore;
import org.egov.assistant.login.Admin;
import org.egov.assistant.mail.TeamMail;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** API 3: an admin sends a message to the team by email. Described in {@code api/openapi.yaml}. */
@RestController
public class ReachOutController {

    /** {@code chat}: the chat to include, or null when the admin wrote from Help directly. */
    public record Request(String text, String chat) {}

    /** {@code replyTo}: where the team will reply; null when the login has no email. */
    public record Sent(String replyTo, boolean chatIncluded) {}

    private static final Logger log = LoggerFactory.getLogger(ReachOutController.class);
    private static final int MOST_CHARS = 1000;
    private static final int MOST_PER_HOUR = 5;

    private final TeamMail team;
    private final ChatService chats;
    private final ChatStore store;

    public ReachOutController(TeamMail team, ChatService chats, ChatStore store) {
        this.team = team;
        this.chats = chats;
        this.store = store;
    }

    @PostMapping("/reach-out")
    public Sent send(@AuthenticationPrincipal Jwt token, @RequestBody Request request) {
        if (!team.on()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Messaging the team isn't set up here.");
        }
        Admin admin = Admin.from(token);
        String text = request.text() == null ? "" : request.text().strip();
        if (text.isEmpty() || text.length() > MOST_CHARS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Please write a message (up to 1,000 characters).");
        }
        if (team.sentInLastHour(admin) >= MOST_PER_HOUR) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                "You've sent several messages in the last hour. The team will reply to those first.");
        }
        List<ChatService.Line> chat = request.chat() != null && store.belongsTo(admin, request.chat())
            ? chats.lines(request.chat()) : List.of();
        try {
            team.send(admin, text, chat);
        }
        catch (MessagingException e) {
            log.warn("A message to the team was saved but not mailed: {}", e.toString());
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Couldn't send it just now. Please try again in a moment.");
        }
        return new Sent(admin.email(), !chat.isEmpty());
    }
}
