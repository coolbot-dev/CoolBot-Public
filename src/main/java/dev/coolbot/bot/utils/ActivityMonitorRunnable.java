package dev.coolbot.bot.utils;

import java.awt.Color;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.GuildActivity;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.managers.GuildDebouncedEmbeds;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.services.lifecycle.LifecycleService;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.exceptions.HierarchyException;
import net.dv8tion.jda.api.exceptions.InsufficientPermissionException;

public class ActivityMonitorRunnable implements Runnable{

    private final LifecycleService lifecycleService = new LifecycleService();

    @Override
    public void run() {

        for (Guild guild : Bot.jda.getGuilds()) {

            try {
                lifecycleService.maybeAutoCreateEligibleApplicationTickets(guild);
                GuildConfig guildConfig = GuildsUtils.findGuildByID(guild.getId());
                GuildFeature activityMonitor = guildConfig.getFeature(GuildFeatureType.ACTIVITYMONITOR);

                if(activityMonitor.isEnabled()) {
                    lifecycleService.maybeAutoPromoteProbationMembers(guild);
                    ZonedDateTime now = ZonedDateTime.now();
                    Role role = guild.getRoleById(activityMonitor.getOption("inactive_role").getValue());
                    String logChannelID = activityMonitor.getOption("log_channel").getValue();
                    boolean dryRun = lifecycleService.getConfig(guild).isActivityRoleDryRun();
                    /** When true, classic Activity Monitor only: no lifecycle inactivity transition from this job. */
                    boolean legacyRoleStrip = lifecycleService.getConfig(guild).isActivityMonitorLegacyRoleStrip();
                    /** When legacy strip is off: after lifecycle cutoff, also replace Discord roles with inactive-only (default true). */
                    boolean discordIsolateOnCutoff = lifecycleService.getConfig(guild).isActivityMonitorDiscordIsolateOnCutoff();
                    int globalCutoff = activityMonitor.getOption("cutoff").getValueAsInt();
                    if (role == null) {
                        Log.info("Activity Monitor: Inactive role not found in " + guild.getName() + " (" + guild.getId() + ")");
                        MessageUtil.sendMessage(guild, logChannelID, "Aborting scheduled activity check, inactive role does not exist or could not be found", null);
                        continue;
                    }
                    boolean doMore = true;
                    for (Member member : guild.getMembers()) {
                        if (member.getUser().isBot()) {
                            continue;
                        }
                        boolean canManage = true;
                        Set<String> ignoredroleIDs = new HashSet<>(activityMonitor.getOption("ignored_roles").getValues());
                        for (Role mRole : member.getRoles()) {
                            if(ignoredroleIDs.contains(mRole.getId())){
                                canManage = false;
                            }
                        }
                        if(!canManage){
                            continue;
                        }
                        if (!legacyRoleStrip && lifecycleService.isAutomationSuppressed(guild, member)) {
                            continue;
                        }
                        if(!doMore){
                            continue;
                        }
                        String memberID = member.getId();
                        String guildID = guild.getId();
                        Optional<GuildActivity> guildActvityByID = DBUtils.findGuildActvityByID(guildID + ":" + memberID);
                        GuildActivity activity;
                        activity = guildActvityByID.orElseGet(() -> (GuildActivity) new GuildActivity(guildID + ":" + memberID).updateSelf());


                        int cutoff = lifecycleService.resolveActivityMonitorInactiveCutoffDays(guild, member, globalCutoff);
                        if (activity.getLastActive().isBefore(now.minusDays(cutoff))) {

                            List<String> roleIDs = new ArrayList<>();
                            for (Role memberRole : member.getRoles()) {
                                if (memberRole.isPublicRole() || memberRole.isManaged()) {
                                    continue;
                                }
                                roleIDs.add(memberRole.getId());
                            }

                            if(member.getRoles().contains(role)){
                                continue;
                            }
                            Log.info("Activity Monitor: " + member.getUser().getName() + " in " + guild.getName() + " has been inactive for " + cutoff + " days, removing roles");

                            if (dryRun) {
                                StringBuilder desc = new StringBuilder();
                                desc.append(member.getAsMention())
                                        .append(" would be marked inactive after ")
                                        .append(cutoff)
                                        .append(" days. ");
                                if (legacyRoleStrip) {
                                    desc.append("Cool Bot would remove their current roles and assign ")
                                            .append(role.getAsMention())
                                            .append(".\nRoles that would be removed:\n");
                                } else {
                                    desc.append("Lifecycle would move them to the inactive stage and apply lifecycle role rules. ");
                                    if (discordIsolateOnCutoff) {
                                        desc.append("Cool Bot would then replace Discord roles with ")
                                                .append(role.getAsMention())
                                                .append(" only.\nCurrent roles (informational):\n");
                                    } else {
                                        desc.append("Discord roles would not be mass-replaced (lifecycle-owned only).\nCurrent roles (informational):\n");
                                    }
                                }
                                if (roleIDs.isEmpty()) {
                                    desc.append("None\n");
                                } else {
                                    for (String roleID : roleIDs) {
                                        desc.append("<@&").append(roleID).append(">\n");
                                    }
                                }
                                EmbedBuilder eb = EmbedUtils.getBuilder().setColor(Color.ORANGE).setTitle("ActivityMonitor - Dry Run Removing Roles")
                                        .setDescription(desc).setFooter("Activity Monitor - Cool Bot " + dev.coolbot.bot.utils.VersionUtils.getDisplayVersion())
                                        .setAuthor(member.getEffectiveName(), null, member.getEffectiveAvatarUrl());
                                GuildDebouncedEmbeds.enqueue(guild, logChannelID, eb.build());
                                continue;
                            }

                            activity.setRoleIDs(roleIDs).setActive(false).updateSelf();
                            boolean[] doMoreBox = new boolean[]{doMore};
                            if (legacyRoleStrip) {
                                queueDiscordStripToInactiveOnly(guild, member, role, activityMonitor, logChannelID, cutoff, doMoreBox);
                                doMore = doMoreBox[0];
                            } else {
                                lifecycleService.handleMemberMarkedInactive(guild, member, activity);
                                if (discordIsolateOnCutoff) {
                                    Log.info("Activity Monitor: lifecycle inactivity for " + member.getEffectiveName() + " in " + guild.getName() + "; queueing Discord inactive-only isolation");
                                    queueDiscordStripToInactiveOnly(guild, member, role, activityMonitor, logChannelID, cutoff, doMoreBox);
                                    doMore = doMoreBox[0];
                                } else {
                                    Log.info("Activity Monitor: lifecycle-only inactivity for " + member.getEffectiveName() + " in " + guild.getName() + " (no Discord mass strip; activityMonitorDiscordIsolateOnCutoff=false)");
                                }
                            }

                        }
                    }
                }
            } catch (Exception e){
                Log.logStackTrace(e, guild, "Activity Monitor Role Removal Runnable");
            }

        }
    }

    /**
     * Replaces assignable Discord roles with only the configured inactive role
     * ({@link Guild#modifyMemberRoles(net.dv8tion.jda.api.entities.Member, net.dv8tion.jda.api.entities.Role)}).
     *
     * @param doMoreHolder single-element array; element 0 set to {@code false} on missing Manage Roles (stops further bulk ops in this guild pass)
     */
    private static void queueDiscordStripToInactiveOnly(
            Guild guild,
            Member member,
            Role inactiveRole,
            GuildFeature activityMonitor,
            String logChannelID,
            int cutoffDays,
            boolean[] doMoreHolder
    ) {
        try {
            guild.modifyMemberRoles(member, inactiveRole).queue(success -> {
                Log.info("Activity Monitor: Removed roles from " + member.getEffectiveName() + " in " + guild.getName());
                StringBuilder desc = new StringBuilder();
                desc.append(member.getAsMention()).append(" has not performed an activity in the last ").append(cutoffDays).append(" days and their roles have been removed.");
                EmbedBuilder eb = EmbedUtils.getBuilder().setColor(Color.RED).setTitle("ActivityMonitor - Removing Roles")
                        .setDescription(desc).setFooter("Activity Monitor - Cool Bot " + dev.coolbot.bot.utils.VersionUtils.getDisplayVersion())
                        .setAuthor(member.getEffectiveName(), null, member.getEffectiveAvatarUrl());
                GuildDebouncedEmbeds.enqueue(guild, logChannelID, eb.build());
            }, failure -> {
                Log.info("Activity Monitor: Failed to remove roles from " + member.getEffectiveName() + " in " + guild.getName());
                StringBuilder desc = new StringBuilder();
                desc.append(member.getAsMention()).append(" has not performed an activity in the last ").append(cutoffDays)
                        .append(" days and Cool Bot encountered an error:  ")
                        .append(failure.getCause()).append(" when attempting to remove roles.");
                EmbedBuilder eb = EmbedUtils.getBuilder().setColor(Color.RED).setTitle("ActivityMonitor - Failure Removing Roles")
                        .setDescription(desc).setFooter("Activity Monitor - Cool Bot " + dev.coolbot.bot.utils.VersionUtils.getDisplayVersion())
                        .setAuthor(member.getEffectiveName(), null, member.getEffectiveAvatarUrl());
                GuildDebouncedEmbeds.enqueue(guild, logChannelID, eb.build());
            });
        } catch (Exception e) {
            if (e instanceof HierarchyException) {
                Log.info("Activity Monitor: Hierarchy Exception when attempting to remove roles from " + member.getEffectiveName() + " in " + guild.getName() + ". Check role hierarchy.");
                if (Boolean.parseBoolean(activityMonitor.getOption("showhierarchyerrors").getValue())) {
                    StringBuilder desc = new StringBuilder();
                    desc.append(member.getAsMention()).append(" has not performed an activity in the last ").append(cutoffDays)
                            .append(" days and Cool Bot encountered an error: `")
                            .append(e.getMessage()).append("` when attempting to remove roles.");
                    EmbedBuilder eb = EmbedUtils.getBuilder().setColor(Color.RED).setTitle("ActivityMonitor - Failure Removing Roles")
                            .setDescription(desc).setFooter("Activity Monitor - Cool Bot " + dev.coolbot.bot.utils.VersionUtils.getDisplayVersion())
                            .setAuthor(member.getEffectiveName(), null, member.getEffectiveAvatarUrl());
                    GuildDebouncedEmbeds.enqueue(guild, logChannelID, eb.build());
                }
            }
            if (e instanceof InsufficientPermissionException) {
                Log.info("Activity Monitor: Insufficient Permission Exception when attempting to remove roles from " + member.getEffectiveName() + " in " + guild.getName() + ". Check bot permissions.");
                MessageUtil.sendMessage(guild, logChannelID, guild.getOwner().getAsMention() + " Cool Bot does not have the required permissions to manage member roles!", null);
                if (doMoreHolder != null && doMoreHolder.length > 0) {
                    doMoreHolder[0] = false;
                }
            }
        }
    }
}
