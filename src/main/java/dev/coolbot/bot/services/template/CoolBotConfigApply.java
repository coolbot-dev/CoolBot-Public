package dev.coolbot.bot.services.template;

import com.google.gson.Gson;
import dev.coolbot.bot.db.dbutils.GuildAIConfigUtils;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.GuildAIConfig;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.RsiCompareConfig;
import dev.coolbot.bot.services.rsi.RsiCompareConfigService;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;

import java.util.Comparator;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Applies coolbot/*.json from a backup zip to the target guild.
 * Sets snowflakeID/guildId to target guild and updates DB.
 * If oldChannelIdToNew and oldRoleIdToNew are provided (from backup id_mapping + apply result),
 * rewrites channel/role IDs in config JSON so references point to the new guild's channels/roles.
 */
public class CoolBotConfigApply {

    private static final Gson gson = GsonUtils.getGson();

    /**
     * Apply config files with optional channel/role ID remapping.
     * @param targetGuildId target guild ID
     * @param coolbotFiles entry name -> JSON content
     * @param oldChannelIdToNew map from backup Discord channel ID to new guild channel ID (can be null)
     * @param oldRoleIdToNew map from backup Discord role ID to new guild role ID (can be null)
     */
    public static void apply(String targetGuildId, Map<String, String> coolbotFiles,
                            Map<String, String> oldChannelIdToNew, Map<String, String> oldRoleIdToNew) {
        if (coolbotFiles == null || coolbotFiles.isEmpty()) return;

        if (coolbotFiles.containsKey("coolbot/guild.json")) {
            try {
                String json = coolbotFiles.get("coolbot/guild.json");
                json = rewriteIdsInJson(json, oldChannelIdToNew, oldRoleIdToNew);
                GuildConfig config = gson.fromJson(json, GuildConfig.class);
                if (config != null) {
                    config.snowflakeID = targetGuildId;
                    config.initFeatures();
                    GuildsUtils.updateGuildByConfigObject(config);
                }
            } catch (Exception e) {
                Log.logStackTrace(e);
            }
        }

        if (coolbotFiles.containsKey("coolbot/ai.json")) {
            try {
                String json = coolbotFiles.get("coolbot/ai.json");
                json = rewriteIdsInJson(json, oldChannelIdToNew, oldRoleIdToNew);
                GuildAIConfig config = gson.fromJson(json, GuildAIConfig.class);
                if (config != null) {
                    config.snowflakeID = targetGuildId;
                    GuildAIConfigUtils.updateGuildAIConfig(config);
                }
            } catch (Exception e) {
                Log.logStackTrace(e);
            }
        }

        if (coolbotFiles.containsKey("coolbot/compare.json")) {
            try {
                String json = coolbotFiles.get("coolbot/compare.json");
                json = rewriteIdsInJson(json, oldChannelIdToNew, oldRoleIdToNew);
                RsiCompareConfig config = gson.fromJson(json, RsiCompareConfig.class);
                if (config != null) {
                    config.snowflakeID = targetGuildId;
                    config.setGuildId(targetGuildId);
                    new RsiCompareConfigService().updateCache(targetGuildId, config);
                    config.updateSelf();
                }
            } catch (Exception e) {
                Log.logStackTrace(e);
            }
        }
    }

    /** Backward compatible: no ID remapping. */
    public static void apply(String targetGuildId, Map<String, String> coolbotFiles) {
        apply(targetGuildId, coolbotFiles, null, null);
    }

    /**
     * Replace channel/role IDs in JSON string. Only replaces quoted values (whole ID strings).
     * Order: longer keys first so a longer ID is not partially replaced.
     */
    private static String rewriteIdsInJson(String json, Map<String, String> oldChannelIdToNew, Map<String, String> oldRoleIdToNew) {
        if (json == null) return null;
        if ((oldChannelIdToNew == null || oldChannelIdToNew.isEmpty()) && (oldRoleIdToNew == null || oldRoleIdToNew.isEmpty())) {
            return json;
        }
        for (Map.Entry<String, String> e : entriesByDescendingKeyLength(oldChannelIdToNew)) {
            json = json.replace("\"" + e.getKey() + "\"", "\"" + e.getValue() + "\"");
        }
        for (Map.Entry<String, String> e : entriesByDescendingKeyLength(oldRoleIdToNew)) {
            json = json.replace("\"" + e.getKey() + "\"", "\"" + e.getValue() + "\"");
        }
        return json;
    }

    private static java.util.List<Map.Entry<String, String>> entriesByDescendingKeyLength(Map<String, String> map) {
        if (map == null || map.isEmpty()) return java.util.Collections.emptyList();
        return map.entrySet().stream()
            .sorted(Comparator.comparingInt((Map.Entry<String, String> e) -> e.getKey().length()).reversed())
            .collect(Collectors.toList());
    }
}
