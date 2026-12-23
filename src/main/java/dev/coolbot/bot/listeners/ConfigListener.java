package dev.coolbot.bot.listeners;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.dbutils.UsersUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.UserConfig;
import dev.coolbot.bot.db.objects.Workflow;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.managers.workflow.WorkflowExecutionContext;
import dev.coolbot.bot.managers.workflow.WorkflowExecutor;
import dev.coolbot.bot.managers.workflow.WorkflowService;
import dev.coolbot.bot.services.lifecycle.LifecycleService;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.events.guild.GuildJoinEvent;
import net.dv8tion.jda.api.events.guild.GuildLeaveEvent;
import net.dv8tion.jda.api.events.guild.member.GuildMemberJoinEvent;
import net.dv8tion.jda.api.events.guild.member.GuildMemberRemoveEvent;
import org.jetbrains.annotations.NotNull;

import static dev.coolbot.bot.utils.Log.logInfo;
import static dev.coolbot.bot.utils.Log.logStackTrace;

public class ConfigListener extends CBGenericListener {

    private final LifecycleService lifecycleService = new LifecycleService();

    public ConfigListener() {
        super();
    }

    @Override
    public void onGuildLeave(@NotNull GuildLeaveEvent event) {
        Guild guild = event.getGuild();
        String id = guild.getId();
        if(Bot.guildManagers.containsKey(id)){
            GuildManager guildManager = Bot.guildManagers.get(id);
            for (JDA jda : guildManager.availableJDAs) {
                try {
                    jda.getGuildById(id).leave().queue();
                } catch (Exception e){
                    Log.error("Encountered an exception when attempting to remove a secondary JDA");
                    Log.logStackTrace(e);
                }
            }
        }
    }

    @Override
    public void onGuildJoin(@NotNull GuildJoinEvent event) {
        try {
            logInfo("onGuildJoin started");
        } catch (Exception e) {
            logStackTrace(e, event.getGuild(), getClass().getSimpleName());
        }
        Guild guild = event.getGuild();
        new GuildConfig(guild.getId()).setOwnerID(guild.getOwnerId()).updateSelf();
        GuildManager joinedManager = new GuildManager(guild);
        joinedManager.availableJDAs.add(event.getJDA());
        Bot.guildManagers.put(guild.getId(), joinedManager);

        if (!GuildsUtils.isGuildInDB(guild.getId())) {
            logInfo("onGuildJoin: Guild not in DB, adding members");
            for (Member member : guild.getMembers()) {
                UsersUtils.addUserToDB(new UserConfig(member.getId()));
            }
        } else {
            logInfo("onGuildJoin: Guild already in DB, skipping member addition");
        }
        logInfo("onGuildJoin finished");
    }

    @Override
    public void onGuildMemberJoin(@NotNull GuildMemberJoinEvent event) {
        try {
            logInfo("onGuildMemberJoin started");
        } catch (Exception e) {
            logStackTrace(e, event.getGuild(), getClass().getSimpleName());
        }
        UsersUtils.addUserToDB(new UserConfig(event.getMember().getId()));
        logInfo("onGuildMemberJoin: Added " + event.getMember().getId() + " to database due to server join");
        lifecycleService.handleMemberJoined(event.getGuild(), event.getMember());
        lifecycleService.maybeAutoCreateApplicationTicketOnJoin(event.getGuild(), event.getMember());

        // Dispatch guild-member-join workflows (skip if guild has none)
        try {
            handleGuildMemberJoinWorkflows(event);
        } catch (Exception e) {
            String guildInfo = event != null && event.getGuild() != null
                    ? "guild " + event.getGuild().getId() + " (" + event.getGuild().getName() + ")"
                    : "unknown guild";
            String memberInfo = event != null && event.getMember() != null
                    ? "member " + event.getMember().getId()
                    : "unknown member";
            Log.error("Guild member join workflow dispatch failed for " + guildInfo + ", " + memberInfo + ": " + e.getMessage(), e);
            if (event != null && event.getGuild() != null) {
                logStackTrace(e, event.getGuild(), getClass().getSimpleName());
            } else {
                logStackTrace(e);
            }
        }


        GuildConfig guildConfig = GuildsUtils.findGuildByID(event.getGuild().getId());
        logInfo("onGuildMemberJoin: Found guildConfig for " + event.getGuild().getName());

        Role role = null;
        try {
            role = event.getGuild().getRoleById(guildConfig.getAutoJoinRoleID());
            logInfo("onGuildMemberJoin: Found auto-join role " + role.getName() + " for " + event.getGuild().getName());
        } catch (Exception e) {
            logInfo("onGuildMemberJoin: Auto-join role not found, skipping role addition");
            return;
        }
        if (role != null) {
            event.getGuild().addRoleToMember(event.getMember(), role).queue();
            logInfo("onGuildMemberJoin: Added " + role.getName() + " to " + event.getMember().getEffectiveName() + " in " + event.getGuild().getName() + " due to first join and autorole");
        } else {
            logInfo("onGuildMemberJoin: Auto-join role was null, skipping role addition");
        }
        logInfo("onGuildMemberJoin finished");
    }

    @Override
    public void onGuildMemberRemove(@NotNull GuildMemberRemoveEvent event) {
        lifecycleService.deleteLifecycleRecord(event.getGuild().getId(), event.getUser().getId());
    }

    /**
     * Runs all active GUILD_MEMBER_JOIN workflows for the guild when a member joins.
     */
    private void handleGuildMemberJoinWorkflows(GuildMemberJoinEvent event) {
        if (event == null || event.getGuild() == null) {
            return;
        }
        String guildId = event.getGuild().getId();
        GuildManager guildManager = Bot.guildManagers.get(guildId);
        if (guildManager == null) {
            return;
        }
        WorkflowService workflowService = new WorkflowService();
        if (!workflowService.hasGuildMemberJoinWorkflows(guildId)) {
            return;
        }
        java.util.List<Workflow> workflows = workflowService.getWorkflowsByGuild(guildId);
        if (workflows == null || workflows.isEmpty()) {
            return;
        }
        for (Workflow workflow : workflows) {
            if (workflow.getType() != Workflow.WorkflowType.GUILD_MEMBER_JOIN || !workflow.isActive()) {
                continue;
            }
            if (workflow.getNodes() == null) {
                continue;
            }
            boolean hasGuildJoinStart = workflow.getNodes().stream()
                    .anyMatch(n -> "guild_join_start".equals(n.getType()));
            if (!hasGuildJoinStart) {
                continue;
            }
            try {
                WorkflowExecutionContext context = WorkflowExecutionContext.createForGuildMemberJoin(event, workflow, guildManager);
                new WorkflowExecutor().execute(workflow, context);
            } catch (Exception e) {
                Log.error("Guild member join workflow execution failed | " + Log.memberContext(event.getMember())
                        + " workflowId=" + workflow.getSnowflakeID()
                        + " error=" + e.getMessage(), e);
            }
        }
    }
}
