package dev.coolbot.bot.interactions.commands.general;

import dev.coolbot.bot.db.objects.GuildMessage;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.Collections;
import java.util.List;

import static dev.coolbot.bot.db.dbutils.GuildMessageUtils.findGuildMessageByID;

public class MessageHistoryCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        String id = ctx.getOptions("id").getAsString();
        GuildMessage guildMessage = findGuildMessageByID(id);
        if (guildMessage == null) {
            ctx.respondE("That message is not cached or does not exist in this channel");
            return;
        }

        if (!ctx.getChannel().getId().equals(guildMessage.getChannelID())) {
            ctx.respond("Unable to find that message in this channel!");
        } else {
            StringBuilder sb = new StringBuilder();
            sb.append("Current content: ```").append(guildMessage.contentRaw).append("```\n");
            List<String> pastContents = new java.util.ArrayList<>(guildMessage.pastContents);
            Collections.reverse(pastContents);
            for (String pastContent : pastContents) {
                sb.append("Before that: ```").append(pastContent).append("```\n");
            }
            ctx.respond(sb.toString());
        }

    }

    @Override
    public String getName() {
        return "history";
    }

    @Override
    public String getHelp() {
        return "Returns the history of a message\nUsage: /history id:id";
    }

    @Override
    public String category() {
        return "Guild";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "id", "The message id", true));
    }
}
