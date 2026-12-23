package dev.coolbot.bot.interactions.commands.tag;

import dev.coolbot.bot.db.objects.Tag;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class TagInfoCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        String name = ctx.getOptions("name").getAsString();
        Tag tag = ctx.getGuildConfig().tagMap.get(name);

        StringBuilder sb = new StringBuilder();
        if (tag != null) {
            sb.append("Owner: ");
            String author = tag.ownerID;
            try {
                author = ctx.getGuild().getMemberById(tag.ownerID).getAsMention();
            } catch (Exception e) {
            }
            sb.append(author);
            sb.append("\n");
            sb.append("Usages: ");
            sb.append(tag.usages);
            sb.append("\n");
            boolean embed = tag.isEmbed();
            sb.append("Is embed: ");
            sb.append(embed);
            sb.append("\n");
            if (embed) {
                sb.append("Title: ");
                sb.append(tag.title);
                sb.append("\n");
            }
            sb.append("Content: ");
            sb.append("```");
            sb.append(tag.content);
            sb.append("```");

            ctx.respond(sb.toString());

        } else {
            ctx.respondE("Tag does not exist!");
        }
    }

    @Override
    public String getName() {
        return "tag info";
    }

    @Override
    public String getHelp() {
        return "Get information about a tag, like it's owner, title, and content\nUsage: /tag info name:name";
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
