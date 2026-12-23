package dev.coolbot.bot.services.analytics;

/**
 * Mutually exclusive voice time buckets per plan: deafened/muted takes priority over alone.
 */
public enum VoicePartition {
    ACTIVE,
    DEAF_MUTED,
    ALONE;

    public static VoicePartition classify(boolean deafOrMuted, boolean aloneNotDeaf) {
        if (deafOrMuted) {
            return DEAF_MUTED;
        }
        if (aloneNotDeaf) {
            return ALONE;
        }
        return ACTIVE;
    }
}
