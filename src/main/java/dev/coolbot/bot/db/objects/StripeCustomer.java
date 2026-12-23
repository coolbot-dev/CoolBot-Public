package dev.coolbot.bot.db.objects;

/**
 * Stripe customer mapping.
 * Stored in collection "stripe_customers".
 */
public class StripeCustomer extends DBObject {
    private String guildId;
    private String stripeCustomerId;
    private String stripeSubscriptionId; // If active subscription
    private String subscriptionStatus; // "active", "canceled", "past_due", etc.
    private long createdAt;

    public StripeCustomer() {
        super(null);
        this.createdAt = System.currentTimeMillis();
    }

    public StripeCustomer(String guildId) {
        super(guildId);
        this.guildId = guildId;
        this.createdAt = System.currentTimeMillis();
    }

    // Getters and setters
    public String getGuildId() { return guildId; }
    public void setGuildId(String guildId) { this.guildId = guildId; }

    public String getStripeCustomerId() { return stripeCustomerId; }
    public void setStripeCustomerId(String stripeCustomerId) { 
        this.stripeCustomerId = stripeCustomerId;
    }

    public String getStripeSubscriptionId() { return stripeSubscriptionId; }
    public void setStripeSubscriptionId(String stripeSubscriptionId) { 
        this.stripeSubscriptionId = stripeSubscriptionId;
    }

    public String getSubscriptionStatus() { return subscriptionStatus; }
    public void setSubscriptionStatus(String subscriptionStatus) { 
        this.subscriptionStatus = subscriptionStatus;
    }

    public long getCreatedAt() { return createdAt; }
    public void setCreatedAt(long createdAt) { this.createdAt = createdAt; }

    @Override
    public int getCurrentVersion() {
        return 1;
    }
}
