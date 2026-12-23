package dev.coolbot.bot.services;

import dev.coolbot.bot.services.ChatCompletionExecutor.PendingUserInput;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class PendingUserInputStore {

    static final long TTL_MS = 15 * 60 * 1000;

    private static final PendingUserInputStore INSTANCE = new PendingUserInputStore();

    public static PendingUserInputStore getInstance() {
        return INSTANCE;
    }

    private final ExpiringRequestStore<Entry> store = new ExpiringRequestStore<>(TTL_MS);

    public static final class Entry {
        public final String requestId;
        public final List<Map<String, Object>> requestMessages;
        public final String toolCallId;
        public final String title;
        public final List<Map<String, Object>> fields;
        public final String threadChannelId;
        public final String guildId;
        public final String userId;
        public final String modelId;
        public final String feature;
        public final PendingInputResumer resumer;
        public final long expiresAt;

        public Entry(String requestId, List<Map<String, Object>> requestMessages, String toolCallId,
                     String title, List<Map<String, Object>> fields, String threadChannelId,
                     String guildId, String userId, String modelId, String feature,
                     PendingInputResumer resumer) {
            this.requestId = requestId;
            this.requestMessages = new ArrayList<>(requestMessages);
            this.toolCallId = toolCallId;
            this.title = title;
            this.fields = new ArrayList<>(fields);
            this.threadChannelId = threadChannelId;
            this.guildId = guildId;
            this.userId = userId;
            this.modelId = modelId;
            this.feature = feature;
            this.resumer = resumer;
            this.expiresAt = System.currentTimeMillis() + TTL_MS;
        }
    }

    public String put(PendingUserInput pending, String threadChannelId, String guildId, String userId,
                      String modelId, String feature, PendingInputResumer resumer) {
        return store.put(requestId -> new Entry(
            requestId,
            pending.requestMessages,
            pending.toolCallId,
            pending.title,
            pending.fields,
            threadChannelId,
            guildId,
            userId,
            modelId,
            feature,
            resumer
        ));
    }

    public Entry get(String requestId) {
        return store.get(requestId);
    }

    public Entry remove(String requestId) {
        return store.remove(requestId);
    }
}
