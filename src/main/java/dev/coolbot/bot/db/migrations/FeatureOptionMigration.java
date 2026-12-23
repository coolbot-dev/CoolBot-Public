package dev.coolbot.bot.db.migrations;

import dev.coolbot.bot.utils.Log;

/**
 * Migration service to convert FeatureOption.value to FeatureOption.values
 * This migration has been completed and is no longer needed.
 */
public class FeatureOptionMigration {
    
    /**
     * Migration has been completed - this method now does nothing.
     */
    public static void runMigration() {
        Log.info("FeatureOption migration already completed in previous version, skipping.");
    }
}
