package org.egov.assistant.chat;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * One answer at a time per chat, also across pods. The lock is short and renewed while the answer is written, so if a pod
 * dies midway the admin can ask again within a minute.
 */
public final class ChatLock implements AutoCloseable {

    private static final Duration SHORT = Duration.ofSeconds(45);
    private static final Duration LONGEST = Duration.ofMinutes(5);
    private static final ScheduledExecutorService RENEWALS =
        Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().daemon().name("chat-lock").factory());

    private final ChatStore store;
    private final String chat;
    private final Instant giveUpAt = Instant.now().plus(LONGEST);
    private final ScheduledFuture<?> renewing;
    private Instant until;

    private ChatLock(ChatStore store, String chat, Instant until) {
        this.store = store;
        this.chat = chat;
        this.until = until;
        this.renewing = RENEWALS.scheduleAtFixedRate(this::renew, 15, 15, TimeUnit.SECONDS);
    }

    /** Null when another answer is still being written. */
    public static ChatLock take(ChatStore store, String chat) {
        Instant until = Instant.now().plus(SHORT);
        return store.lock(chat, until) ? new ChatLock(store, chat, until) : null;
    }

    private synchronized void renew() {
        Instant next = Instant.now().plus(SHORT);
        try {
            if (next.isAfter(giveUpAt) || !store.extend(chat, until, next)) {
                renewing.cancel(false);
                return;
            }
            until = next;
        }
        catch (RuntimeException e) {
            // The database is away for a moment: tried again in 15 seconds.
        }
    }

    @Override
    public synchronized void close() {
        renewing.cancel(false);
        store.unlock(chat, until);
    }
}
