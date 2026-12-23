package dev.coolbot.bot.interactions.commands.tag;

import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.Tag;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class TagCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        String name = ctx.getOptions("name").getAsString();
        GuildConfig guildConfig = ctx.getGuildConfig();
        Tag tag = guildConfig.tagMap.get(name);
        tag.usages++;
        guildConfig.tagMap.put(tag.name, tag);
        ctx.updateGuildConfig(guildConfig);

        if (tag != null) {
            if (tag.isEmbed()) {
                ctx.respondEmbed(tag.toEmbed(ctx.getMember().getEffectiveName()));
            } else {
                ctx.respond(tag.toString());
            }

        } else {
            ctx.respondE("Tag does not exist!");
        }
    }

    @Override
    public String getName() {
        return "t";
    }

    @Override
    public String getHelp() {
        return "Tag command\nUsage: /t name:name";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "name", "The tag to use", true)
                .setAutoComplete(true));
    }

    @Override
    public String category() {
        return "Tag";
    }
}
