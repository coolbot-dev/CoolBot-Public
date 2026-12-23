package dev.coolbot.bot.managers.guild.features;

/**
 * Status of a feature for dashboard display.
 * ACTIVE = fully supported; DEPRECATED = still works but discouraged or partially broken;
 * DISABLED = non-functional, do not enable.
 */
public enum FeatureStatus {
    ACTIVE,
    DEPRECATED,
    DISABLED
}
