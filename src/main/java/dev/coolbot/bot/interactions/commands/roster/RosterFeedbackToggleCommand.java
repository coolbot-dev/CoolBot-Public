package dev.coolbot.bot.interactions.commands.roster;

import dev.coolbot.bot.db.dbutils.RosterFeedbackOptinUtils;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.entities.Role;

import java.util.List;

public class RosterFeedbackToggleCommand extends CommandBase {

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        if (ctx.getGuild() == null) {
            ctx.respondE("This command only works in a guild!");
            return;
        }
        
        // Check if user has view_rosters permission
        if (!hasViewRosterPermission(ctx)) {
            ctx.respondE("You don't have permission to use roster commands!");
            return;
        }

        String userId = ctx.getAuthorId();
        String guildId = ctx.getGuild().getId();
        
        boolean currentStatus = RosterFeedbackOptinUtils.getOptinStatus(userId, guildId);
        boolean newStatus = !currentStatus;
        RosterFeedbackOptinUtils.setOptinStatus(userId, guildId, newStatus);
        
        String statusText = newStatus ? "enabled" : "disabled";
        ctx.respondE("Roster feedback requests are now " + statusText + ". You will " + 
                    (newStatus ? "receive" : "not receive") + " DM requests to rate rosters after they end.");
    }

    @Override
    public String getName() {
        return "rstr feedback";
    }

    @Override
    public String getHelp() {
        return "Toggle post-event feedback requests via DM";
    }

    @Override
    public String category() {
        return "Roster";
    }
    
    private boolean hasViewRosterPermission(SlashCommandContext ctx) {
        List<String> viewRoleIds = ctx.getGuildConfig().getFeature(GuildFeatureType.ROSTER).getOption("view_role").getValues();
        
        // If view_role is not configured, everyone can view
        if (viewRoleIds.isEmpty()) {
            return true;
        }
        
        // Add create_role and manage_role to the list of allowed roles (OR logic)
        viewRoleIds.addAll(ctx.getGuildConfig().getFeature(GuildFeatureType.ROSTER).getOption("create_role").getValues());
        viewRoleIds.addAll(ctx.getGuildConfig().getFeature(GuildFeatureType.ROSTER).getOption("manage_role").getValues());
        
        // Check if member has any of the allowed roles
        for (String roleId : viewRoleIds) {
            if (roleId == null || roleId.equals("DEFAULT_VALUE") || roleId.equals("unknown")) {
                continue;
            }
            Role role = ctx.getGuild().getRoleById(roleId);
            if (role != null && ctx.getMember().getRoles().contains(role)) {
                return true;
            }
        }
        
        return false;
    }
}

