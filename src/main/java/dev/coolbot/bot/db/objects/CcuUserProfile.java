package dev.coolbot.bot.db.objects;

/**
 * Stores the CCU pricing policy for a dashboard user in the ccu_user_profiles collection.
 * Keyed by userId (dashboard user ID).
 */
public class CcuUserProfile {
    /** Dashboard user ID (unique index key in Mongo). */
    public String userId;
    public CcuPricingPolicy pricingPolicy;
    public long updatedAt;
}
