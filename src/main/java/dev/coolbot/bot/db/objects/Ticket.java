package dev.coolbot.bot.db.objects;

import net.dv8tion.jda.api.entities.Message;

import java.time.OffsetDateTime;
import java.util.*;

public class Ticket extends DBObject {
    private int number;
    private String guildId;
    private String categoryId;
    private String initatiorID;
    private Map<String, String> users;
    private String handlerID;
    private Map<String, String> staff;
    private String subject;
    private TicketStatus status;
    private List<TicketMessage> messages;
    private String closeReason;
    private String transcriptChannelId;
    /** Epoch millis when ticket was closed; null until closed. Used for archiving (e.g. show last 3 months). */
    private Long closedAt;
    /** Epoch millis of the last meaningful ticket activity (message or management action). */
    private Long lastActivityAt;
    /** Discord user id of the last actor, when known. */
    private String lastActivityUserId;
    /** Which side caused the last activity. */
    private TicketActivitySide lastActivitySide;


    public Ticket(String snowflakeID, int number, String initatiorID, String initiatorName) {
        super(snowflakeID);
        this.number = number;
        status = TicketStatus.WAITING_FIRST_RESPONSE;
        this.initatiorID = initatiorID;
        users = new HashMap<>();
        users.put(initatiorID, initiatorName);
        this.staff = new HashMap<>();
        messages = new ArrayList<>();
    }

    public Ticket(String snowflakeID, int number, String categoryId, String initatiorID, String initiatorName) {
        super(snowflakeID);
        this.number = number;
        this.categoryId = categoryId;
        status = TicketStatus.WAITING_FIRST_RESPONSE;
        this.initatiorID = initatiorID;
        users = new HashMap<>();
        users.put(initatiorID, initiatorName);
        this.staff = new HashMap<>();
        messages = new ArrayList<>();
    }

    public String getCategoryId() {
        return categoryId;
    }

    public Ticket setCategoryId(String categoryId) {
        this.categoryId = categoryId;
        return this;
    }

    public String getGuildId() {
        return guildId;
    }

    public Ticket setGuildId(String guildId) {
        this.guildId = guildId;
        return this;
    }

    public String getSubject() {
        return subject;
    }

    public Map<String, String> getStaff() {
        return staff;
    }

    public Map<String, String> getUsers() {
        return users;
    }

    public String getInitatiorID() {
        return initatiorID;
    }

    public String getHandlerID() {
        return handlerID;
    }
    public Ticket setHandlerID(String handlerID) {
        this.handlerID = handlerID;
        return this;
    }

    public int getNumber() {
        return number;
    }

    public Ticket addUser(String id, String name){
        users.put(id, name);
        return this;
    }
    public Ticket removeUser(String id) {
        if (users != null) users.remove(id);
        return this;
    }
    public boolean isUser(String id){
        return users.containsKey(id);
    }
    public Ticket addStaff(String id, String name){
        staff.put(id, name);
        return this;
    }
    public boolean isStaff(String id){
        return staff.containsKey(id);
    }

    public Ticket setSubject(String subject) {
        this.subject = subject;
        return this;
    }

    public TicketStatus getStatus() {
        return status;
    }

    public Ticket setStatus(TicketStatus status) {
        this.status = status;
        return this;
    }

    public Ticket addMessage(TicketMessage message){
        this.messages.add(message);
        return this;
    }

    public List<TicketMessage> getMessages() {
        return messages;
    }

    public Ticket setCloseReason(String closeReason) {
        this.closeReason = closeReason;
        return this;
    }

    public String getCloseReason() {
        return closeReason;
    }

    public String getTranscriptChannelId() {
        return transcriptChannelId;
    }

    public Ticket setTranscriptChannelId(String transcriptChannelId) {
        this.transcriptChannelId = transcriptChannelId;
        return this;
    }

    public Long getClosedAt() {
        return closedAt;
    }

    public Ticket setClosedAt(Long closedAt) {
        this.closedAt = closedAt;
        return this;
    }

    public Long getLastActivityAt() {
        return lastActivityAt;
    }

    public Ticket setLastActivityAt(Long lastActivityAt) {
        this.lastActivityAt = lastActivityAt;
        return this;
    }

    public String getLastActivityUserId() {
        return lastActivityUserId;
    }

    public Ticket setLastActivityUserId(String lastActivityUserId) {
        this.lastActivityUserId = lastActivityUserId;
        return this;
    }

    public TicketActivitySide getLastActivitySide() {
        return lastActivitySide;
    }

    public Ticket setLastActivitySide(TicketActivitySide lastActivitySide) {
        this.lastActivitySide = lastActivitySide;
        return this;
    }

    public Ticket touchActivity(String actorUserId, TicketActivitySide side) {
        this.lastActivityAt = System.currentTimeMillis();
        this.lastActivityUserId = actorUserId;
        this.lastActivitySide = side;
        return this;
    }

    public static class TicketMessage{
        private String messageID;
        private final String authorID;
        private final long timestamp;
        private final String authorProfileURL;
        private final String content;
        private final List<String> pastContents = new ArrayList<>();
        private final List<String> attachments;

        public TicketMessage(String messageID, String authorID, OffsetDateTime timestamp, String authorProfileURL, String content, List<Message.Attachment> attachments) {
            this.messageID = messageID;
            this.authorID = authorID;
            this.timestamp = timestamp.toEpochSecond();
            this.authorProfileURL = authorProfileURL;
            this.content = content;
            this.attachments = new ArrayList<>();
            attachments.forEach(attachment -> {this.attachments.add(attachment.getUrl());});
        }

        public String getMessageID() {
            return messageID;
        }

        public long getTimestamp() {
            return timestamp;
        }

        public String getAuthorID() {
            return authorID;
        }

        public String getAuthorProfileURL() {
            return authorProfileURL;
        }

        public String getContent() {
            return content;
        }

        public List<String> getAttachments() {
            return attachments;
        }

    }
    public enum TicketStatus{
        WAITING_FIRST_RESPONSE,
        WAITING_USER_RESPONSE,
        WAITING_STAFF_RESPONSE,
        CLOSED;
    }

    public enum TicketActivitySide {
        USER,
        STAFF,
        SYSTEM
    }
}
