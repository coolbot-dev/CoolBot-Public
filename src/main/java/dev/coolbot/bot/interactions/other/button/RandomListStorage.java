package dev.coolbot.bot.interactions.other.button;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Shared storage for random list participants by message ID
 */
public class RandomListStorage {
    private static final Map<String, Set<String>> participantsMap = new ConcurrentHashMap<>();
    
    public static Set<String> getParticipants(String messageId) {
        return participantsMap.computeIfAbsent(messageId, k -> new LinkedHashSet<>());
    }
    
    public static void addParticipant(String messageId, String userId) {
        getParticipants(messageId).add(userId);
    }
    
    public static void removeParticipant(String messageId, String userId) {
        Set<String> participants = participantsMap.get(messageId);
        if (participants != null) {
            participants.remove(userId);
        }
    }
    
    public static List<String> getParticipantsList(String messageId) {
        Set<String> participants = participantsMap.get(messageId);
        if (participants == null || participants.isEmpty()) {
            return new ArrayList<>();
        }
        return new ArrayList<>(participants);
    }
}


