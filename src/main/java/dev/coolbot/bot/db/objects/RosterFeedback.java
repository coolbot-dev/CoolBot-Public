package dev.coolbot.bot.db.objects;

import java.util.UUID;

public class RosterFeedback extends DBObject {
    private String rosterId;
    private String userId;
    private int rating; // 1-5
    private String comment; // optional
    private long timestamp;

    public RosterFeedback(String rosterId, String userId, int rating, String comment) {
        super(UUID.randomUUID().toString().substring(0, 16).replaceAll("-", ""));
        this.rosterId = rosterId;
        this.userId = userId;
        this.rating = rating;
        this.comment = comment;
        this.timestamp = System.currentTimeMillis();
    }

    public String getRosterId() {
        return rosterId;
    }

    public void setRosterId(String rosterId) {
        this.rosterId = rosterId;
    }

    public String getUserId() {
        return userId;
    }

    public void setUserId(String userId) {
        this.userId = userId;
    }

    public int getRating() {
        return rating;
    }

    public void setRating(int rating) {
        this.rating = rating;
    }

    public String getComment() {
        return comment;
    }

    public void setComment(String comment) {
        this.comment = comment;
    }

    public long getTimestamp() {
        return timestamp;
    }

    public void setTimestamp(long timestamp) {
        this.timestamp = timestamp;
    }
}

