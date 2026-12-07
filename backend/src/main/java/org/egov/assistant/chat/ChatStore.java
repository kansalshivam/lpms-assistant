package org.egov.assistant.chat;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.egov.assistant.login.Admin;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Saves chats in Postgres (tables: {@code db/migration/V1__tables.sql}). */
@Component
public class ChatStore {

    private static final Logger log = LoggerFactory.getLogger(ChatStore.class);

    private final JdbcTemplate db;
    private final int keepDays;

    public ChatStore(JdbcTemplate db, @Value("${assistant.keep-chats-days}") int keepDays) {
        this.db = db;
        this.keepDays = keepDays;
    }

    public String start(Admin admin) {
        String id = UUID.randomUUID().toString();
        db.update("insert into chat (id, account, person, created_at, last_at) values (?, ?, ?, now(), now())",
            id, admin.account(), admin.id());
        return id;
    }

    /** A chat can only be used by the admin who started it, in the same account. */
    public boolean belongsTo(Admin admin, String chat) {
        return !db.queryForList("select 1 from chat where id = ? and account = ? and person = ?", chat, admin.account(), admin.id())
            .isEmpty();
    }

    public List<String> messages(String chat) {
        return db.queryForList("select message from chat_message where chat_id = ? order by seq", String.class, chat);
    }

    public void add(String chat, String message) {
        db.update("insert into chat_message (chat_id, seq, message) values (?, "
            + "(select coalesce(max(seq), 0) + 1 from chat_message where chat_id = ?), ?)", chat, chat, message);
        db.update("update chat set last_at = now() where id = ?", chat);
    }

    public Map<String, String> numbers(String chat) {
        Map<String, String> numbers = new LinkedHashMap<>();
        db.query("select stand_in, number from chat_number where chat_id = ?",
            row -> { numbers.put(row.getString(1), row.getString(2)); }, chat);
        return numbers;
    }

    public void addNumber(String chat, String standIn, String number) {
        db.update("insert into chat_number (chat_id, stand_in, number) values (?, ?, ?) on conflict do nothing", chat, standIn, number);
    }

    public void addTokens(String account, ClaudeClient.Reply reply) {
        db.update("insert into token_use (account, input_tokens, output_tokens, cached_tokens, created_at) values (?, ?, ?, ?, now())",
            account, reply.inputTokens(), reply.outputTokens(), reply.cachedTokens());
    }

    public long tokensToday(String account) {
        Long used = db.queryForObject("select coalesce(sum(input_tokens + output_tokens), 0) from token_use "
            + "where account = ? and created_at >= ?", Long.class, account, at(Instant.now().truncatedTo(ChronoUnit.DAYS)));
        return used == null ? 0 : used;
    }

    /** Takes the chat for one answer; false while another answer is still being written. */
    boolean lock(String chat, Instant until) {
        return db.update("update chat set busy_until = ? where id = ? and (busy_until is null or busy_until < now())",
            at(until), chat) == 1;
    }

    /** Holds the chat for longer, if this answer still has it. */
    boolean extend(String chat, Instant held, Instant until) {
        return db.update("update chat set busy_until = ? where id = ? and busy_until = ?", at(until), chat, at(held)) == 1;
    }

    void unlock(String chat, Instant held) {
        db.update("update chat set busy_until = null where id = ? and busy_until = ?", chat, at(held));
    }

    /** Every night: deletes chats and team messages older than the set number of days (0 = keep them all). */
    @Scheduled(cron = "0 30 3 * * *")
    public void deleteOld() {
        if (keepDays <= 0) {
            return;
        }
        Timestamp before = at(Instant.now().minus(Duration.ofDays(keepDays)));
        int chats = db.update("delete from chat where last_at < ?", before);
        db.update("delete from team_message where created_at < ?", before);
        log.info("Deleted {} chats older than {} days", chats, keepDays);
    }

    /** To the microsecond, as Postgres keeps it, so a lock's time compares equal later. */
    private static Timestamp at(Instant time) {
        return Timestamp.from(time.truncatedTo(ChronoUnit.MICROS));
    }
}
