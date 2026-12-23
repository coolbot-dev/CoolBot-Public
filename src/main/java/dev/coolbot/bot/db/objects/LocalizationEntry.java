package dev.coolbot.bot.db.objects;

import java.util.Date;

/**
 * Represents an approved localization entry in the database.
 * Maps internal Star Citizen keys to human-readable display names.
 */
public class LocalizationEntry extends DBObject {
    private String key;              // Internal key (e.g., "item_Name20mm_Tungsten")
    private String value;            // Display name (e.g., "20mm Tungsten Round")
    private String category;         // "weapon" or "vehicle"
    private String source;           // "file", "user_submission", "admin"
    private String submittedBy;      // Discord user ID who submitted (if user_submission)
    private String approvedBy;       // Discord user ID who approved
    private Date createdAt;
    private Date updatedAt;
    private int usageCount;          // Track how often this localization is used

    public LocalizationEntry(String snowflakeID) {
        super(snowflakeID);
        this.createdAt = new Date();
        this.updatedAt = new Date();
        this.usageCount = 0;
        this.source = "admin";
    }

    // Getters
    public String getKey() {
        return key;
    }

    public String getValue() {
        return value;
    }

    public String getCategory() {
        return category;
    }

    public String getSource() {
        return source;
    }

    public String getSubmittedBy() {
        return submittedBy;
    }

    public String getApprovedBy() {
        return approvedBy;
    }

    public Date getCreatedAt() {
        return createdAt;
    }

    public Date getUpdatedAt() {
        return updatedAt;
    }

    public int getUsageCount() {
        return usageCount;
    }

    // Setters with fluent interface
    public LocalizationEntry setKey(String key) {
        this.key = key;
        return this;
    }

    public LocalizationEntry setValue(String value) {
        this.value = value;
        return this;
    }

    public LocalizationEntry setCategory(String category) {
        this.category = category;
        return this;
    }

    public LocalizationEntry setSource(String source) {
        this.source = source;
        return this;
    }

    public LocalizationEntry setSubmittedBy(String submittedBy) {
        this.submittedBy = submittedBy;
        return this;
    }

    public LocalizationEntry setApprovedBy(String approvedBy) {
        this.approvedBy = approvedBy;
        return this;
    }

    public LocalizationEntry setCreatedAt(Date createdAt) {
        this.createdAt = createdAt;
        return this;
    }

    public LocalizationEntry setUpdatedAt(Date updatedAt) {
        this.updatedAt = updatedAt;
        return this;
    }

    public LocalizationEntry setUsageCount(int usageCount) {
        this.usageCount = usageCount;
        return this;
    }

    public LocalizationEntry incrementUsageCount() {
        this.usageCount++;
        return this;
    }

    @Override
    public String toString() {
        return "LocalizationEntry{" +
                "key='" + key + '\'' +
                ", value='" + value + '\'' +
                ", category='" + category + '\'' +
                ", source='" + source + '\'' +
                ", usageCount=" + usageCount +
                '}';
    }
}






