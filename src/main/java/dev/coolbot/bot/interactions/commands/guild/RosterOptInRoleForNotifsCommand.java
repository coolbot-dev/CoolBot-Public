package dev.coolbot.bot.interactions.commands.guild;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class RosterOptInRoleForNotifsCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        GuildFeature roster = ctx.getGuildConfig().getFeature(GuildFeatureType.ROSTER);
        if(!roster.isEnabled()){
            ctx.respond("Roster is not enabled in this guild!", true);
            return;
        }
        boolean hasManage = false;
        Member member = ctx.getMember();
        Guild guild = ctx.getGuild();
        for (String roleId : roster.getOption("manage_role").getValues()) {
            if (roleId == null || roleId.equals("DEFAULT_VALUE") || roleId.equals("unknown")) {
                continue;
            }
            if (member.getRoles().contains(guild.getRoleById(roleId))) {
                hasManage = true;
                break;
            }
        }
        if(!hasManage){
            ctx.respond("You cannot opt in users as you do not have the manage_role", true);
            return;
        }

        Role role = ctx.getOptions("role").getAsRole();
        List<Member> membersWithRoles = guild.getMembersWithRoles(role);
        for (Member roleMember : membersWithRoles) {
            if(roleMember.getUser().getId().equals(ctx.getSelfUser().getId())){
                continue;
            }
            roleMember.getUser().openPrivateChannel().queue(ch -> {
                ch.sendMessage(member.getEffectiveName() + " has opted you in for notifications when new rosters are linked in "
                        + guild.getName() + " because you have the " + role.getName() + " role.\nUse the command /rstr notifications in that server to opt-out").queue();
            }, Log::logStackTrace);
        }

        ctx.respond(membersWithRoles.size() + " users opted-in for link notifications!", true);

    }

    @Override
    public String getName() {
        return "rosternotifoptin";
    }

    @Override
    public String getHelp() {
        return "Opt-in all users with a role to receive roster notifications in this guild";
    }

    @Override
    public String category() {
        return "Guild";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.ROLE, "role", "The role to opt-in", true));
    }
}
