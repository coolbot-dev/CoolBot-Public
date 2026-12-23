package dev.coolbot.bot.db.objects;

/**
 * Per-server settings for CCU community listings in the ccu_server_settings collection.
 * Keyed by serverId (Discord guild snowflake).
 */
public class CcuServerSettings {
    /** Discord guild ID (unique index key in Mongo). */
    public String serverId;
    /** Whether server-scoped CCU listings are visible to members of this server. */
    public boolean listingEnabled;
    /** Dashboard user ID of the last updater. */
    public String updatedBy;
    public long updatedAt;
}
