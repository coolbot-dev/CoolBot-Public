package dev.coolbot.bot.services;

import dev.coolbot.bot.services.ChatCompletionExecutor.PendingRosterPublish;

public class PendingRosterPublishStore {

    static final long TTL_MS = 15 * 60 * 1000;

    private static final PendingRosterPublishStore INSTANCE = new PendingRosterPublishStore();

    public static PendingRosterPublishStore getInstance() {
        return INSTANCE;
    }

    private final ExpiringRequestStore<Entry> store = new ExpiringRequestStore<>(TTL_MS);

    public static final class Entry {
        public final String requestId;
        public final PendingRosterPublish pending;
        public final String threadChannelId;
        public final PendingRosterPublishResumer resumer;
        public final long expiresAt;

        public Entry(String requestId, PendingRosterPublish pending, String threadChannelId,
                     PendingRosterPublishResumer resumer) {
            this.requestId = requestId;
            this.pending = pending;
            this.threadChannelId = threadChannelId;
            this.resumer = resumer;
            this.expiresAt = System.currentTimeMillis() + TTL_MS;
        }
    }

    public String put(PendingRosterPublish pending, String threadChannelId, PendingRosterPublishResumer resumer) {
        return store.put(requestId -> new Entry(requestId, pending, threadChannelId, resumer));
    }

    public Entry get(String requestId) {
        return store.get(requestId);
    }

    public Entry remove(String requestId) {
        return store.remove(requestId);
    }
}
