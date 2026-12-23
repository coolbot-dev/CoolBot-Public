package dev.coolbot.bot.interactions.commands.roster;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.RosterUtil;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.entities.Role;

import java.util.List;

public class RosterRepostCommand extends CommandBase {


    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {

        // Check if member has any of the create roles
        List<String> createRoleIds = ctx.getGuildConfig().getFeature(GuildFeatureType.ROSTER).getOption("create_role").getValues();
        boolean hasCreatePermission = false;
        for (String roleId : createRoleIds) {
            if (roleId == null || roleId.equals("DEFAULT_VALUE") || roleId.equals("unknown")) {
                continue;
            }
            Role role = ctx.getGuild().getRoleById(roleId);
            if (role != null && ctx.getMember().getRoles().contains(role)) {
                hasCreatePermission = true;
                break;
            }
        }
        
        if(!hasCreatePermission){
            ctx.respondE("You do not have the roster create role!");
            return;
        }

        ctx.getEvent().deferReply().setEphemeral(true).queue();
        boolean clearSuccess = RosterUtil.clearChannel(ctx.getGuild(), ctx.getChannel().getId());
        boolean postSuccess = RosterUtil.postToChannel(ctx.getGuild(), ctx.getChannel().getId());

        ctx.respond("Done! Clear success: " + clearSuccess + ", Post success: " + postSuccess, true);

    }

    @Override
    public String getName() {
        return "roster repost";
    }

    @Override
    public String getHelp() {
        return "Repost all the rosters that are linked to the channel where the command is ran";
    }
}
