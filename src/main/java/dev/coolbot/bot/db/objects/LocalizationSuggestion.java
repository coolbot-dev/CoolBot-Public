package dev.coolbot.bot.db.objects;

import java.util.Date;

/**
 * Represents a pending localization suggestion awaiting admin approval.
 */
public class LocalizationSuggestion extends DBObject {
    private String key;              // Internal key being localized
    private String suggestedValue;   // Proposed display name
    private String category;         // "weapon" or "vehicle"
    private String currentValue;     // What the current localization shows
    private String submittedBy;      // Discord user ID who submitted
    private String status;           // "pending", "approved", "rejected"
    private String dmMessageId;      // ID of approval DM message for editing
    private String reviewedBy;       // Discord user ID who reviewed
    private Date reviewedAt;
    private Date createdAt;

    public LocalizationSuggestion(String snowflakeID) {
        super(snowflakeID);
        this.status = "pending";
        this.createdAt = new Date();
    }

    // Getters
    public String getKey() {
        return key;
    }

    public String getSuggestedValue() {
        return suggestedValue;
    }

    public String getCategory() {
        return category;
    }

    public String getCurrentValue() {
        return currentValue;
    }

    public String getSubmittedBy() {
        return submittedBy;
    }

    public String getStatus() {
        return status;
    }

    public String getDmMessageId() {
        return dmMessageId;
    }

    public String getReviewedBy() {
        return reviewedBy;
    }

    public Date getReviewedAt() {
        return reviewedAt;
    }

    public Date getCreatedAt() {
        return createdAt;
    }

    // Setters with fluent interface
    public LocalizationSuggestion setKey(String key) {
        this.key = key;
        return this;
    }

    public LocalizationSuggestion setSuggestedValue(String suggestedValue) {
        this.suggestedValue = suggestedValue;
        return this;
    }

    public LocalizationSuggestion setCategory(String category) {
        this.category = category;
        return this;
    }

    public LocalizationSuggestion setCurrentValue(String currentValue) {
        this.currentValue = currentValue;
        return this;
    }

    public LocalizationSuggestion setSubmittedBy(String submittedBy) {
        this.submittedBy = submittedBy;
        return this;
    }

    public LocalizationSuggestion setStatus(String status) {
        this.status = status;
        return this;
    }

    public LocalizationSuggestion setDmMessageId(String dmMessageId) {
        this.dmMessageId = dmMessageId;
        return this;
    }

    public LocalizationSuggestion setReviewedBy(String reviewedBy) {
        this.reviewedBy = reviewedBy;
        return this;
    }

    public LocalizationSuggestion setReviewedAt(Date reviewedAt) {
        this.reviewedAt = reviewedAt;
        return this;
    }

    public LocalizationSuggestion setCreatedAt(Date createdAt) {
        this.createdAt = createdAt;
        return this;
    }

    @Override
    public String toString() {
        return "LocalizationSuggestion{" +
                "key='" + key + '\'' +
                ", suggestedValue='" + suggestedValue + '\'' +
                ", category='" + category + '\'' +
                ", status='" + status + '\'' +
                ", submittedBy='" + submittedBy + '\'' +
                '}';
    }
}






