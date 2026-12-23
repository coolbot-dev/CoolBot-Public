package dev.coolbot.bot.interactions.commands.tag;

import dev.coolbot.bot.db.objects.Tag;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class TagRawCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        String name = ctx.getOptions("name").getAsString();
        Tag tag = ctx.getGuildConfig().tagMap.get(name);

        if (tag != null) {
            if (tag.isEmbed()) {
                ctx.respond("Title: `" + tag.title + "`" +
                        "\nContent: ```" + tag.content + "```");
            } else {
                ctx.respond("```" + tag + "```");
            }

        } else {
            ctx.respondE("Tag does not exist!");
        }
    }

    @Override
    public String getName() {
        return "tag raw";
    }

    @Override
    public String getHelp() {
        return "Tag command\nUsage: /tag raw name:name";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "name", "The tag to get", true)
                .setAutoComplete(true));
    }

    @Override
    public String category() {
        return "Tag";
    }
}
