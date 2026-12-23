package dev.coolbot.bot.managers.workflow;

import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.entities.Guild;

import java.time.ZonedDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Service that provides managed system variables for workflows.
 * These are read-only variables that reflect current bot/guild state.
 * They are automatically computed and cannot be modified by users.
 */
public class ManagedSystemVariablesService {
    
    /**
     * Builds a map of managed system variables for the given guild.
     * These variables are automatically updated based on current state.
     * 
     * @param guildId The guild ID
     * @param guild The guild object (can be null if not available)
     * @return Map of variable names to values
     */
    public Map<String, Object> buildManagedVariables(String guildId, Guild guild) {
        Map<String, Object> managedVars = new HashMap<>();
        
        try {
            // Roster information
            buildRosterVariables(managedVars, guildId);
            
            // Guild statistics
            if (guild != null) {
                buildGuildStatistics(managedVars, guild);
            }
            
        // Time information
        buildTimeVariables(managedVars);
        
        // Bot uptime
        buildBotUptimeVariables(managedVars);
            
        } catch (Exception e) {
            Log.error("Error building managed system variables for guild " + guildId, e);
        }
        
        return managedVars;
    }
    
    /**
     * Builds roster-related variables.
     */
    private void buildRosterVariables(Map<String, Object> vars, String guildId) {
        try {
            // Find next scheduled roster (has scheduledPostTime in the future, not posted yet)
            long nowSeconds = ZonedDateTime.now(ZoneId.of("UTC")).toEpochSecond();
            
            // Get all rosters for the guild
            List<Roster> allRosters = DBUtils.findRostersByServer(guildId);
            
            // Find next scheduled roster (all rosters that have been posted/linked and have a future startTime)
            // "Linked" means the roster has been posted to Discord (has messageID and is not a draft)
            long nowMillis = nowSeconds * 1000;
            Optional<Roster> nextScheduled = allRosters.stream()
                .filter(r -> !r.isDraft()) // Not a draft (linked rosters are not drafts)
                .filter(r -> r.getMessageID() != null && !r.getMessageID().isEmpty()) // Posted/Linked (has messageID)
                .filter(r -> r.getStartTimeMs() > 0 && r.getStartTimeMs() > nowMillis) // Future startTime
                .sorted((r1, r2) -> Long.compare(r1.getStartTimeMs(), r2.getStartTimeMs())) // Sort by startTime ascending
                .findFirst();

            if (nextScheduled.isPresent()) {
                Roster roster = nextScheduled.get();
                vars.put("next_scheduled_roster_id", roster.getSnowflakeID());
                vars.put("next_scheduled_roster_name", roster.getName() != null ? roster.getName() : "");
                vars.put("next_scheduled_roster_start_time", roster.getStartTimeMs());
                // Don't include scheduledPostTime since we're using startTime instead
            } else {
                vars.put("next_scheduled_roster_id", null);
                vars.put("next_scheduled_roster_name", null);
                vars.put("next_scheduled_roster_start_time", null);
            }
            
            
        } catch (Exception e) {
            Log.error("Error building roster variables for guild " + guildId, e);
            // Set null values on error
            vars.put("next_scheduled_roster_id", null);
            vars.put("next_scheduled_roster_name", null);
            vars.put("next_scheduled_roster_start_time", null);
        }
    }
    
    /**
     * Builds guild statistics variables.
     */
    private void buildGuildStatistics(Map<String, Object> vars, Guild guild) {
        try {
            vars.put("guild_member_count", guild.getMemberCount());
            vars.put("guild_boost_level", guild.getBoostTier().getKey());
            vars.put("guild_boost_count", guild.getBoostCount());
            vars.put("guild_verification_level", guild.getVerificationLevel().name());
            vars.put("guild_owner_id", guild.getOwnerId());
            
            // Count channels
            vars.put("guild_total_channels", guild.getChannels().size());
            vars.put("guild_text_channels", guild.getTextChannels().size());
            vars.put("guild_voice_channels", guild.getVoiceChannels().size());
            
            // Count active voice channels (channels with members)
            long activeVoiceChannels = guild.getVoiceChannels().stream()
                .filter(channel -> !channel.getMembers().isEmpty())
                .count();
            vars.put("guild_active_voice_channels", activeVoiceChannels);
            
            // Count roles
            vars.put("guild_total_roles", guild.getRoles().size());
            
            // Guild creation time
            vars.put("guild_created_at", guild.getTimeCreated().toInstant().toEpochMilli());
            
            // Member status counts
            int onlineCount = 0;
            int idleCount = 0;
            int dndCount = 0;
            int offlineCount = 0;
            
            for (net.dv8tion.jda.api.entities.Member member : guild.getMembers()) {
                net.dv8tion.jda.api.OnlineStatus status = member.getOnlineStatus();
                if (status == net.dv8tion.jda.api.OnlineStatus.ONLINE) {
                    onlineCount++;
                } else if (status == net.dv8tion.jda.api.OnlineStatus.IDLE) {
                    idleCount++;
                } else if (status == net.dv8tion.jda.api.OnlineStatus.DO_NOT_DISTURB) {
                    dndCount++;
                } else {
                    offlineCount++;
                }
            }
            
            vars.put("guild_online_members", onlineCount);
            vars.put("guild_idle_members", idleCount);
            vars.put("guild_dnd_members", dndCount);
            vars.put("guild_offline_members", offlineCount);
            
        } catch (Exception e) {
            Log.error("Error building guild statistics for guild " + guild.getId(), e);
        }
    }
    
    /**
     * Builds time-related variables.
     */
    private void buildTimeVariables(Map<String, Object> vars) {
        long now = System.currentTimeMillis();
        long nowSeconds = now / 1000;
        
        vars.put("current_timestamp_ms", now);
        vars.put("current_timestamp_s", nowSeconds);
        
        // Current date/time components (UTC)
        ZonedDateTime nowUTC = ZonedDateTime.now(ZoneId.of("UTC"));
        vars.put("current_year", nowUTC.getYear());
        vars.put("current_month", nowUTC.getMonthValue());
        vars.put("current_day", nowUTC.getDayOfMonth());
        vars.put("current_hour", nowUTC.getHour());
        vars.put("current_minute", nowUTC.getMinute());
        vars.put("current_second", nowUTC.getSecond());
        vars.put("current_day_of_week", nowUTC.getDayOfWeek().getValue()); // 1=Monday, 7=Sunday
        vars.put("current_day_of_year", nowUTC.getDayOfYear());
        vars.put("current_week_of_year", nowUTC.get(java.time.temporal.WeekFields.ISO.weekOfWeekBasedYear()));
        
        // Time helper flags
        int dayOfWeek = nowUTC.getDayOfWeek().getValue(); // 1=Monday, 7=Sunday
        vars.put("is_weekend", dayOfWeek == 6 || dayOfWeek == 7); // Saturday or Sunday
        vars.put("is_weekday", dayOfWeek >= 1 && dayOfWeek <= 5); // Monday through Friday
    }
    
    /**
     * Builds bot uptime variables.
     */
    private void buildBotUptimeVariables(Map<String, Object> vars) {
        try {
            if (dev.coolbot.bot.Bot.startTime > 0) {
                long uptimeMs = System.currentTimeMillis() - dev.coolbot.bot.Bot.startTime;
                long uptimeS = uptimeMs / 1000;
                
                vars.put("bot_uptime_ms", uptimeMs);
                vars.put("bot_uptime_s", uptimeS);
                vars.put("bot_start_time", dev.coolbot.bot.Bot.startTime);
            } else {
                vars.put("bot_uptime_ms", 0L);
                vars.put("bot_uptime_s", 0L);
                vars.put("bot_start_time", 0L);
            }
        } catch (Exception e) {
            Log.error("Error building bot uptime variables", e);
            vars.put("bot_uptime_ms", 0L);
            vars.put("bot_uptime_s", 0L);
            vars.put("bot_start_time", 0L);
        }
    }
}

