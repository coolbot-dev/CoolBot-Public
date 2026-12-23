package dev.coolbot.bot.interactions.commands.guild;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.interactions.commands.DefaultMemberPermissions;

public class GuildUpdateCommandsCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        Bot.guildManagers.get(ctx.getGuild().getId()).addGuildSpecificCommands();
        ctx.respondE("Commands have been updated, refresh the discord client!");
    }

    @Override
    public String getName() {
        return "guild cmdrefresh";
    }

    @Override
    public String getHelp() {
        return "Refresh guild commands";
    }
    @Override
    public String category() {
        return "Guild";
    }

    @Override
    public DefaultMemberPermissions getPerms() {
        return DefaultMemberPermissions.enabledFor(Permission.MANAGE_SERVER);
    }
}
