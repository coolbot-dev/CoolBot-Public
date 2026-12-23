package dev.coolbot.bot.services;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.ReplaceOptions;
import com.theokanning.openai.completion.chat.ChatMessage;
import com.theokanning.openai.completion.chat.SystemMessage;
import com.theokanning.openai.completion.chat.AssistantMessage;
import com.theokanning.openai.completion.chat.UserMessage;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.utils.Log;
import org.bson.Document;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static com.mongodb.client.model.Filters.eq;

/**
 * Service for managing conversation history for Discord AI chat.
 * Persists to the ai_conversations collection (and ai_conversation_message_links for reply threading).
 * <p>
 * Entry points that log here:
 * <ul>
 *   <li><b>@mention / reply in channel</b> (MessageListener) - key: guildId:channelId</li>
 *   <li><b>/gpt thread</b> (ModernGPTThread) - key: guildId:threadChannelId</li>
 * </ul>
 * Other AI calls (analytics dashboard chat, KB draft, summarize, RAG rewrite, etc.) are single-turn
 * or non-Discord and do not use this collection.
 */
public class AIConversationHistoryService {

    private static final int MAX_HISTORY_MESSAGES = 15; // Last 15 user/assistant pairs
    private static final long TTL_MS = 120 * 60 * 1000; // 120 minutes
    private static final int CONVERSATION_SCHEMA_REVISION = 2;
    private static final String CONVERSATIONS_COLLECTION = "ai_conversations";
    private static final String MESSAGE_LINKS_COLLECTION = "ai_conversation_message_links";

    private static class ConversationEntry {
        String conversationKey;
        String guildId;
        String channelId;
        String systemPrompt;
        List<ChatMessage> messages;
        long lastAccessTime;

        ConversationEntry(String conversationKey, String guildId, String channelId) {
            this.conversationKey = conversationKey;
            this.guildId = guildId;
            this.channelId = channelId;
            this.systemPrompt = null;
            this.messages = new ArrayList<>();
            this.lastAccessTime = System.currentTimeMillis();
        }
    }

    private final Map<String, ConversationEntry> historyCache = new ConcurrentHashMap<>();

    private static final class StoredMessage {
        String role;
        String content;

        StoredMessage(String role, String content) {
            this.role = role;
            this.content = content;
        }
    }

    public String resolveConversationKey(String guildId, String channelId, String referencedBotMessageId) {
        String defaultKey = defaultConversationKey(guildId, channelId);
        if (referencedBotMessageId == null || referencedBotMessageId.isBlank()) {
            return defaultKey;
        }
        try {
            MongoCollection<Document> links = Bot.database.getCollection(MESSAGE_LINKS_COLLECTION);
            Document doc = links.find(eq("snowflakeID", referencedBotMessageId)).first();
            if (doc == null) {
                Log.debug("[AIConversationHistory] No conversation link for referenced message " + referencedBotMessageId + ", using default key " + defaultKey);
                return defaultKey;
            }
            String linkedGuildId = doc.getString("guildId");
            String linkedChannelId = doc.getString("channelId");
            if (!guildId.equals(linkedGuildId) || !channelId.equals(linkedChannelId)) {
                Log.warn("[AIConversationHistory] Referenced message " + referencedBotMessageId
                        + " maps to a different context (guild=" + linkedGuildId
                        + ", channel=" + linkedChannelId + "), using default key " + defaultKey);
                return defaultKey;
            }
            String conversationKey = doc.getString("conversationKey");
            if (conversationKey == null || conversationKey.isBlank()) {
                return defaultKey;
            }
            Log.info("[AIConversationHistory] Resolved referenced message " + referencedBotMessageId + " to conversation " + conversationKey);
            return conversationKey;
        } catch (Exception e) {
            Log.warn("[AIConversationHistory] Failed to resolve conversation link for referenced message " + referencedBotMessageId + ": " + e.getMessage());
            return defaultKey;
        }
    }
    
    /**
     * Add a user message and assistant response to the conversation history.
     * 
     * @param guildId Guild ID
     * @param channelId Channel ID
     * @param userMessage User's message
     * @param assistantMessage Assistant's response
     */
    public void addMessage(String guildId, String channelId, ChatMessage userMessage, ChatMessage assistantMessage) {
        addMessage(guildId, channelId, defaultConversationKey(guildId, channelId), userMessage, assistantMessage, null);
    }

    public void upsertSystemPrompt(String guildId, String channelId, String conversationKey, String systemPrompt) {
        if (systemPrompt == null || systemPrompt.isBlank()) {
            return;
        }
        String key = (conversationKey != null && !conversationKey.isBlank())
                ? conversationKey
                : defaultConversationKey(guildId, channelId);
        ConversationEntry entry = historyCache.computeIfAbsent(key, k -> loadConversationFromDbOrCreate(key, guildId, channelId));
        entry.lastAccessTime = System.currentTimeMillis();

        if (entry.systemPrompt == null || !entry.systemPrompt.equals(systemPrompt)) {
            entry.systemPrompt = systemPrompt;
            saveConversationToDb(entry);
            Log.debug("[AIConversationHistory] Updated system prompt for conversation " + key);
        }
    }

    public void addMessage(String guildId, String channelId, String conversationKey,
                           ChatMessage userMessage, ChatMessage assistantMessage,
                           String assistantDiscordMessageId) {
        String key = (conversationKey != null && !conversationKey.isBlank())
                ? conversationKey
                : defaultConversationKey(guildId, channelId);
        ConversationEntry entry = historyCache.computeIfAbsent(key, k -> loadConversationFromDbOrCreate(key, guildId, channelId));

        entry.messages.add(userMessage);
        entry.messages.add(assistantMessage);
        entry.lastAccessTime = System.currentTimeMillis();

        // Keep only last MAX_HISTORY_MESSAGES pairs (each pair = 2 messages)
        int maxMessages = MAX_HISTORY_MESSAGES * 2;
        if (entry.messages.size() > maxMessages) {
            // Remove oldest messages (keep last maxMessages)
            int removeCount = entry.messages.size() - maxMessages;
            entry.messages.subList(0, removeCount).clear();
        }

        saveConversationToDb(entry);
        if (assistantDiscordMessageId != null && !assistantDiscordMessageId.isBlank()) {
            saveMessageLink(assistantDiscordMessageId, key, guildId, channelId);
        }

        Log.debug("Added message to conversation history for " + key + " (total: " + entry.messages.size() + " messages)");
    }

    /**
     * Links a Discord message ID to a conversation so that replies to that message resolve to the same thread.
     * Call this when the bot sends a reply (e.g. in the reply success callback) so the conversation key can be resolved later.
     */
    public void linkAssistantMessageToConversation(String assistantMessageId, String conversationKey, String guildId, String channelId) {
        if (assistantMessageId == null || assistantMessageId.isBlank() || conversationKey == null || conversationKey.isBlank()) {
            return;
        }
        saveMessageLink(assistantMessageId, conversationKey, guildId, channelId);
    }
    
    /**
     * Get conversation history for a channel.
     * 
     * @param guildId Guild ID
     * @param channelId Channel ID
     * @return List of ChatMessages (up to last 3 user/assistant pairs)
     */
    public List<ChatMessage> getHistory(String guildId, String channelId) {
        return getHistoryByConversationKey(defaultConversationKey(guildId, channelId));
    }

    public List<ChatMessage> getHistoryByConversationKey(String conversationKey) {
        String key = conversationKey;
        if (key == null || key.isBlank()) {
            return new ArrayList<>();
        }
        ConversationEntry entry = historyCache.get(key);
        if (entry == null) {
            entry = loadConversationFromDb(key);
            if (entry != null) {
                historyCache.put(key, entry);
            }
        }

        if (entry == null) {
            return new ArrayList<>();
        }

        if ((System.currentTimeMillis() - entry.lastAccessTime) > TTL_MS) {
            historyCache.remove(key);
            return new ArrayList<>();
        }

        entry.lastAccessTime = System.currentTimeMillis();
        return new ArrayList<>(entry.messages);
    }
    
    /**
     * Clear conversation history for a channel.
     * 
     * @param guildId Guild ID
     * @param channelId Channel ID
     */
    public void clearHistory(String guildId, String channelId) {
        String key = defaultConversationKey(guildId, channelId);
        historyCache.remove(key);
        Log.debug("Cleared conversation history for " + key);
    }
    
    /**
     * Clean up expired conversation entries (older than TTL).
     * Should be called periodically by a scheduler.
     */
    public void cleanupExpired() {
        long now = System.currentTimeMillis();
        int removed = 0;
        
        historyCache.entrySet().removeIf(entry -> {
            boolean expired = (now - entry.getValue().lastAccessTime) > TTL_MS;
            if (expired) {
                Log.debug("Removing expired conversation history: " + entry.getKey());
            }
            return expired;
        });
        
        if (removed > 0) {
            Log.debug("Cleaned up " + removed + " expired conversation histories");
        }
    }
    
    /**
     * Get the number of active conversations.
     */
    public int getActiveConversationCount() {
        return historyCache.size();
    }

    private static String defaultConversationKey(String guildId, String channelId) {
        return guildId + ":" + channelId;
    }

    private ConversationEntry loadConversationFromDbOrCreate(String conversationKey, String guildId, String channelId) {
        ConversationEntry existing = loadConversationFromDb(conversationKey);
        if (existing != null) {
            return existing;
        }
        return new ConversationEntry(conversationKey, guildId, channelId);
    }

    private ConversationEntry loadConversationFromDb(String conversationKey) {
        try {
            MongoCollection<Document> collection = Bot.database.getCollection(CONVERSATIONS_COLLECTION);
            Document doc = collection.find(eq("snowflakeID", conversationKey)).first();
            if (doc == null) return null;

            String guildId = doc.getString("guildId");
            String channelId = doc.getString("channelId");
            ConversationEntry entry = new ConversationEntry(conversationKey, guildId, channelId);
            String systemPrompt = doc.getString("systemPrompt");
            if (systemPrompt != null && !systemPrompt.isBlank()) {
                entry.systemPrompt = systemPrompt;
            }
            Long lastAccess = doc.getLong("lastAccessTime");
            if (lastAccess != null) {
                entry.lastAccessTime = lastAccess;
            }

            List<Document> storedMessages = doc.getList("messages", Document.class);
            if (storedMessages != null) {
                for (Document m : storedMessages) {
                    String role = m.getString("role");
                    String content = m.getString("content");
                    ChatMessage chat = fromStored(role, content);
                    if (chat != null) {
                        entry.messages.add(chat);
                    }
                }
            }
            return entry;
        } catch (Exception e) {
            Log.warn("[AIConversationHistory] Failed to load conversation " + conversationKey + " from DB: " + e.getMessage());
            return null;
        }
    }

    private void saveConversationToDb(ConversationEntry entry) {
        try {
            MongoCollection<Document> collection = Bot.database.getCollection(CONVERSATIONS_COLLECTION);
            List<Document> storedMessages = new ArrayList<>();
            for (ChatMessage m : entry.messages) {
                StoredMessage stored = toStored(m);
                if (stored == null) continue;
                Document msgDoc = new Document("role", stored.role)
                        .append("content", stored.content != null ? stored.content : "");
                storedMessages.add(msgDoc);
            }

            Document doc = new Document("snowflakeID", entry.conversationKey)
                    .append("conversationKey", entry.conversationKey)
                    .append("revision", CONVERSATION_SCHEMA_REVISION)
                    .append("guildId", entry.guildId)
                    .append("channelId", entry.channelId)
                    .append("systemPrompt", entry.systemPrompt)
                    .append("messages", storedMessages)
                    .append("lastAccessTime", entry.lastAccessTime)
                    .append("updatedAt", System.currentTimeMillis());

            collection.replaceOne(eq("snowflakeID", entry.conversationKey), doc, new ReplaceOptions().upsert(true));
        } catch (Exception e) {
            Log.warn("[AIConversationHistory] Failed to save conversation " + entry.conversationKey + " to DB: " + e.getMessage());
        }
    }

    private void saveMessageLink(String assistantMessageId, String conversationKey, String guildId, String channelId) {
        try {
            MongoCollection<Document> collection = Bot.database.getCollection(MESSAGE_LINKS_COLLECTION);
            Document link = new Document("snowflakeID", assistantMessageId)
                    .append("messageId", assistantMessageId)
                    .append("conversationKey", conversationKey)
                    .append("guildId", guildId)
                    .append("channelId", channelId)
                    .append("updatedAt", System.currentTimeMillis());
            collection.replaceOne(eq("snowflakeID", assistantMessageId), link, new ReplaceOptions().upsert(true));
        } catch (Exception e) {
            Log.warn("[AIConversationHistory] Failed to save message link for " + assistantMessageId + ": " + e.getMessage());
        }
    }

    private StoredMessage toStored(ChatMessage message) {
        if (message == null) return null;
        String role = "user";
        if (message instanceof SystemMessage) role = "system";
        else if (message instanceof AssistantMessage) role = "assistant";
        String content = "";
        try {
            content = message.getTextContent();
        } catch (Exception ignored) {
        }
        return new StoredMessage(role, content != null ? content : "");
    }

    private ChatMessage fromStored(String role, String content) {
        String safe = content != null ? content : "";
        if ("system".equalsIgnoreCase(role)) {
            return new SystemMessage(safe);
        }
        if ("assistant".equalsIgnoreCase(role)) {
            return new AssistantMessage(safe);
        }
        return new UserMessage(safe);
    }
}
