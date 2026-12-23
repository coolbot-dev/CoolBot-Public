package dev.coolbot.bot.services.analytics;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.UserAnalytics;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;

import java.util.*;
import java.util.concurrent.TimeUnit;

/**
 * Scheduled task that assigns a leaderboard role to the top X users based on analytics leaderboard.
 * Runs every couple hours and ensures only the top users have the role.
 */
public class LeaderboardRoleManager {

    public static void schedule() {
        // Run every 2 hours with 5 minute initial delay
        Bot.scheduler.scheduleAtFixedRate(() -> {
            try {
                updateLeaderboardRoles();
            } catch (Exception e) {
                Log.error("LeaderboardRoleManager task failed: " + e.getMessage(), e);
            }
        }, 5, 2, TimeUnit.HOURS);
        Log.info("LeaderboardRoleManager scheduled to run every 2 hours");
    }

    private static void updateLeaderboardRoles() {
        int guildsProcessed = 0;
        int rolesAssigned = 0;
        int rolesRemoved = 0;
        int errors = 0;

        for (Guild guild : Bot.jda.getGuilds()) {
            try {
                GuildManager guildManager = Bot.guildManagers.get(guild.getId());
                if (guildManager == null) {
                    continue;
                }

                GuildFeature analyticsFeature = guildManager.getConfig().getFeature(GuildFeatureType.ANALYTICS);
                if (!analyticsFeature.isEnabled()) {
                    continue;
                }

                // Check if leaderboard role feature is configured
                String leaderboardRoleId = analyticsFeature.getOption("leaderboard_role").getValue();
                if (leaderboardRoleId == null || leaderboardRoleId.equals("DEFAULT_VALUE") || leaderboardRoleId.equals("unknown") || leaderboardRoleId.isEmpty()) {
                    continue; // Not configured, skip this guild
                }

                String topUsersCountStr = analyticsFeature.getOption("top_users_for_role").getValue();
                int topUsersCount = 0;
                if (topUsersCountStr != null && !topUsersCountStr.equals("DEFAULT_VALUE") && !topUsersCountStr.equals("unknown") && !topUsersCountStr.isEmpty()) {
                    try {
                        topUsersCount = Integer.parseInt(topUsersCountStr);
                    } catch (NumberFormatException e) {
                        // Invalid value, default to 0
                        topUsersCount = 0;
                    }
                }
                if (topUsersCount <= 0) {
                    continue; // Not configured or invalid, skip this guild
                }

                Role leaderboardRole = guild.getRoleById(leaderboardRoleId);
                if (leaderboardRole == null) {
                    Log.warn("LeaderboardRoleManager: Role not found in " + guild.getName() + " (" + guild.getId() + ")");
                    continue;
                }

                // Get leaderboard entries
                // Note: engagement scores are already calculated using the retention window, so we don't need to filter buckets again
                List<LeaderboardEntry> leaderboardEntries = new ArrayList<>();

                for (String key : guildManager.getUserAnalyticsKeys()) {
                    String userId = key.split(":")[0];
                    UserAnalytics ua = guildManager.getUserAnalytics(userId);
                    if (ua == null || ua.getEngagementScore() <= 0.0) continue;

                    // We only need the engagement score for sorting, not the individual totals
                    // The score is already calculated and stored in UserAnalytics

                    // Get member data
                    Member discordMember = guild.getMemberById(userId);
                    if (discordMember == null) {
                        // Skip users who left the server
                        continue;
                    }

                    leaderboardEntries.add(new LeaderboardEntry(userId, ua.getEngagementScore()));
                }

                // Sort by score descending
                leaderboardEntries.sort((a, b) -> Double.compare(b.score, a.score));

                // Excluded roles: users with any of these roles still appear on leaderboard but won't receive the leaderboard role
                Set<String> excludedRoleIds = new HashSet<>();
                try {
                    for (String roleId : analyticsFeature.getOption("excluded_roles").getValues()) {
                        if (roleId != null && !roleId.isEmpty() && !roleId.equals("DEFAULT_VALUE") && !roleId.equals("unknown")) {
                            excludedRoleIds.add(roleId);
                        }
                    }
                } catch (Exception ignored) {
                    // Option may not exist or have no values
                }

                // Walk down the sorted list; skip users with an excluded role and keep going until we have topUsersCount eligible users (all get the role)
                Set<String> topUserIds = new HashSet<>();
                for (LeaderboardEntry entry : leaderboardEntries) {
                    if (topUserIds.size() >= topUsersCount) break;
                    Member member = guild.getMemberById(entry.userId);
                    if (member == null) continue;
                    boolean hasExcludedRole = excludedRoleIds.stream().anyMatch(roleId -> member.getRoles().stream().anyMatch(r -> r.getId().equals(roleId)));
                    if (hasExcludedRole) continue;
                    topUserIds.add(entry.userId);
                }

                // Get all members who currently have the role
                Set<String> membersWithRole = new HashSet<>();
                for (Member member : guild.getMembersWithRoles(leaderboardRole)) {
                    membersWithRole.add(member.getId());
                }

                // Assign role to top users who don't have it
                for (String userId : topUserIds) {
                    if (!membersWithRole.contains(userId)) {
                        Member member = guild.getMemberById(userId);
                        if (member != null) {
                            try {
                                guild.addRoleToMember(member, leaderboardRole).queue(
                                    success -> Log.debug("LeaderboardRoleManager: Assigned role to " + member.getEffectiveName() + " in " + guild.getName()),
                                    failure -> Log.warn("LeaderboardRoleManager: Failed to assign role to " + userId + " in " + guild.getName() + ": " + failure.getMessage())
                                );
                                rolesAssigned++;
                            } catch (Exception e) {
                                Log.warn("LeaderboardRoleManager: Exception assigning role to " + userId + " in " + guild.getName() + ": " + e.getMessage());
                            }
                        }
                    }
                }

                // Remove role from members who have it but aren't in top users
                for (String userId : membersWithRole) {
                    if (!topUserIds.contains(userId)) {
                        Member member = guild.getMemberById(userId);
                        if (member != null) {
                            try {
                                guild.removeRoleFromMember(member, leaderboardRole).queue(
                                    success -> Log.debug("LeaderboardRoleManager: Removed role from " + member.getEffectiveName() + " in " + guild.getName()),
                                    failure -> Log.warn("LeaderboardRoleManager: Failed to remove role from " + userId + " in " + guild.getName() + ": " + failure.getMessage())
                                );
                                rolesRemoved++;
                            } catch (Exception e) {
                                Log.warn("LeaderboardRoleManager: Exception removing role from " + userId + " in " + guild.getName() + ": " + e.getMessage());
                            }
                        }
                    }
                }

                guildsProcessed++;
            } catch (Exception e) {
                errors++;
                Log.error("LeaderboardRoleManager: Error processing guild " + guild.getId() + ": " + e.getMessage(), e);
            }
        }

        if (guildsProcessed > 0) {
            Log.info("LeaderboardRoleManager: Processed " + guildsProcessed + " guilds, assigned " + rolesAssigned + " roles, removed " + rolesRemoved + " roles" + (errors > 0 ? ", " + errors + " errors" : ""));
        }
    }

    private static class LeaderboardEntry {
        final String userId;
        final double score;

        LeaderboardEntry(String userId, double score) {
            this.userId = userId;
            this.score = score;
        }
    }
}

