package dev.coolbot.bot.db.migrations;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.managers.guild.features.FeatureOption;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.entities.channel.ChannelType;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import org.bson.Document;

import java.util.HashSet;
import java.util.Set;

import static dev.coolbot.bot.db.dbutils.DBUtils.getAllObjectByColl;
import static dev.coolbot.bot.utils.GsonUtils.getGson;

/**
 * Migration to update FeatureOption metadata (optional, multi-select, min, max) 
 * from default feature definitions for all existing guild configs.
 */
public class FeatureOptionMetadataMigration {
    
    /**
     * Runs the migration to update FeatureOption metadata for all guild configs.
     * This should be called during bot startup.
     */
    public static void runMigration() {
        try {
            Log.info("Starting FeatureOption metadata migration...");
            
            int updatedGuilds = 0;
            int totalGuilds = 0;
            
            // Get all guild configs from the database
            var guildDocuments = getAllObjectByColl("guilds");
            for (Document guildDoc : guildDocuments) {
                totalGuilds++;
                GuildConfig guildConfig = getGson().fromJson(guildDoc.toJson(), GuildConfig.class);
                
                try {
                    boolean guildUpdated = updateGuildFeatureOptions(guildConfig);
                    if (guildUpdated) {
                        updatedGuilds++;
                        Log.debug(String.format("Updated feature options for guild %s", guildConfig.getGuildID()));
                    }
                } catch (Exception e) {
                    Log.error(String.format("Failed to update guild config %s: %s", guildConfig.getGuildID(), e.getMessage()), e);
                }
            }
            
            Log.info(String.format("FeatureOption metadata migration completed. Updated %d out of %d guild configs", updatedGuilds, totalGuilds));
            
        } catch (Exception e) {
            Log.error("FeatureOption metadata migration failed: " + e.getMessage(), e);
            throw new RuntimeException("FeatureOption metadata migration failed", e);
        }
    }
    
    /**
     * Updates feature options for a specific guild config with metadata from default definitions.
     * 
     * @param guildConfig the guild config to update
     * @return true if any updates were made, false otherwise
     */
    private static boolean updateGuildFeatureOptions(GuildConfig guildConfig) {
        boolean updated = false;
        
        // Initialize features if they don't exist
        if (guildConfig.getFeatures() == null || guildConfig.getFeatures().isEmpty()) {
            guildConfig.initFeatures();
            updated = true;
        }
        
        // Update each feature's options with metadata from default definitions
        try {
            for (GuildFeature guildFeature : guildConfig.getFeatures()) {
                try {
                    GuildFeatureType featureType = guildFeature.getType();
                    
                    // Skip if feature type is null or invalid
                    if (featureType == null) {
                        Log.warn(String.format("Skipping feature with null type in guild %s", guildConfig.getGuildID()));
                        continue;
                    }
                    
                    // Get default options for this feature type
                    if (featureType.options() != null && !featureType.options().isEmpty()) {
                        for (FeatureOption defaultOption : featureType.options()) {
                            FeatureOption existingOption = guildFeature.getOption(defaultOption.getName());
                            
                            // Check if we need to update metadata
                            if (needsMetadataUpdate(existingOption, defaultOption)) {
                                // Create updated option with correct metadata but preserve existing values
                                FeatureOption updatedOption = createUpdatedOption(existingOption, defaultOption);
                                guildFeature.setOption(updatedOption);
                                updated = true;
                                
                                Log.debug(String.format("Updated option '%s' for feature '%s' in guild %s", 
                                        defaultOption.getName(), featureType.getName(), guildConfig.getGuildID()));
                            }
                        }
                    }
                } catch (Exception e) {
                    Log.error(String.format("Error processing feature in guild %s: %s", guildConfig.getGuildID(), e.getMessage()), e);
                }
            }
        } catch (Exception e) {
            Log.error(String.format("Error processing features for guild %s: %s", guildConfig.getGuildID(), e.getMessage()), e);
        }
        
        // Save changes if any updates were made
        if (updated) {
            guildConfig.updateSelf();
        }
        
        return updated;
    }
    
    /**
     * Checks if an existing option needs metadata updates by comparing with default option.
     * 
     * @param existing the existing option
     * @param defaultOption the default option with correct metadata
     * @return true if metadata needs updating
     */
    private static boolean needsMetadataUpdate(FeatureOption existing, FeatureOption defaultOption) {
        // If existing option is unknown/empty, it needs updating
        if (existing.getName().equals("Unknown")) {
            return true;
        }
        
        // Check if metadata fields differ
        return existing.isOptional() != defaultOption.isOptional() ||
               existing.isAllowMultiple() != defaultOption.isAllowMultiple() ||
               existing.getMin() != defaultOption.getMin() ||
               existing.getMax() != defaultOption.getMax();
    }
    
    /**
     * Creates an updated option with correct metadata but preserves existing values.
     * 
     * @param existing the existing option with current values
     * @param defaultOption the default option with correct metadata
     * @return updated option with correct metadata and preserved values
     */
    private static FeatureOption createUpdatedOption(FeatureOption existing, FeatureOption defaultOption) {
        // If existing option is unknown, use the default option
        if (existing.getName().equals("Unknown")) {
            return defaultOption;
        }
        
        // Create new option with correct metadata but preserve existing values
        FeatureOption updatedOption = new FeatureOption(
            defaultOption.type,
            defaultOption.channelType,
            defaultOption.name,
            "", // Empty initial value, we'll set the existing values
            defaultOption.getMin(),
            defaultOption.getMax(),
            defaultOption.getDescription(),
            defaultOption.isAllowMultiple(),
            defaultOption.isOptional()
        );
        
        // Preserve existing values
        if (existing.getValues() != null && !existing.getValues().isEmpty()) {
            updatedOption.setValue(existing.getValues().toArray(new String[0]));
        }
        
        return updatedOption;
    }
}
