package dev.coolbot.bot.interactions.commands.general;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import net.dv8tion.jda.api.JDA;

public class PingCommand extends CommandBase {
    public void handle(SlashCommandContext ctx) {
        JDA jda = ctx.getJDA();
        jda.getRestPing().queue((ping) -> ctx.getEvent().replyFormat("REST API Ping %sms : Websocket Ping %sms", ping, jda.getGatewayPing()).queue());
    }

    @Override
    public String getName() {
        return "ping";
    }

    @Override
    public boolean isGuildCommand() {
        return false;
    }

    @Override
    public String getHelp() {
        return "Shows current bot ping\nUsage: /bot ping";
    }

}
