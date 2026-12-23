package dev.coolbot.bot.interactions.commands.general;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.services.coordination.VoiceIdentityRegistry;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.SelfUser;

public class InviteCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) {
        StringBuilder res = new StringBuilder();
        res.append("Cool Bot invite link: https://discord.com/oauth2/authorize?client_id=")
                .append(ctx.getJDA().getSelfUser().getId())
                .append("&permissions=")
                .append(395811352144L | Permission.PRIORITY_SPEAKER.getRawValue())
                .append("&scope=bot\n");
        for (JDA slimJDA : Bot.slimJDAs) {
            SelfUser slimUser = slimJDA.getSelfUser();
            res.append(slimUser.getName()).append(" (worker) invite link: ")
                    .append(VoiceIdentityRegistry.workerInviteUrl(slimUser.getApplicationId()))
                    .append('\n');
        }
        ctx.respond(res.toString());
    }

    @Override
    public String getName() {
        return "invite";
    }

    @Override
    public String getHelp() {
        return "Sends the bot's invite link\nUsage: /invite";
    }

    @Override
    public boolean isGuildCommand() {
        return false;
    }
}
