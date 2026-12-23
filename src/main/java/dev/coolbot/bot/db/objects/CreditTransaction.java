package dev.coolbot.bot.db.objects;

import java.util.UUID;

/**
 * Credit purchase/usage history.
 * Stored in collection "credit_transactions".
 */
public class CreditTransaction extends DBObject {
    private String guildId;
    private String userId; // Who initiated
    private String type; // "PURCHASE", "USAGE", "REFUND", "FREE_ALLOCATION"
    private double amount; // Credits/tokens
    private String stripePaymentIntentId; // If purchase
    private String stripeSubscriptionId; // If subscription
    private String description;
    private long timestamp;

    public CreditTransaction() {
        super(UUID.randomUUID().toString());
        this.timestamp = System.currentTimeMillis();
    }

    public CreditTransaction(String guildId, String userId, String type, double amount) {
        super(UUID.randomUUID().toString());
        this.guildId = guildId;
        this.userId = userId;
        this.type = type;
        this.amount = amount;
        this.timestamp = System.currentTimeMillis();
    }

    // Getters and setters
    public String getGuildId() { return guildId; }
    public void setGuildId(String guildId) { this.guildId = guildId; }

    public String getUserId() { return userId; }
    public void setUserId(String userId) { this.userId = userId; }

    public String getType() { return type; }
    public void setType(String type) { this.type = type; }

    public double getAmount() { return amount; }
    public void setAmount(double amount) { this.amount = amount; }

    public String getStripePaymentIntentId() { return stripePaymentIntentId; }
    public void setStripePaymentIntentId(String stripePaymentIntentId) { 
        this.stripePaymentIntentId = stripePaymentIntentId;
    }

    public String getStripeSubscriptionId() { return stripeSubscriptionId; }
    public void setStripeSubscriptionId(String stripeSubscriptionId) { 
        this.stripeSubscriptionId = stripeSubscriptionId;
    }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public long getTimestamp() { return timestamp; }
    public void setTimestamp(long timestamp) { this.timestamp = timestamp; }

    @Override
    public int getCurrentVersion() {
        return 1;
    }
}
