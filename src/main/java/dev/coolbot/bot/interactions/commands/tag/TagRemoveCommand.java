package dev.coolbot.bot.interactions.commands.tag;

import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.Tag;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class TagRemoveCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        String name = ctx.getOptions("name").getAsString();
        GuildConfig guildConfig = ctx.getGuildConfig();
        Tag tag = guildConfig.tagMap.get(name);


        if (tag != null) {
            if (tag.ownerID.equals(ctx.getAuthorId())) {
                ctx.respond("Removed tag `" + tag.name + "`!");
            } else {
                ctx.respondE("You do not own that tag!");
                return;
            }
            guildConfig.tagMap.remove(tag.name);
            ctx.updateGuildConfig(guildConfig);
        } else {
            ctx.respondE("Tag does not exist!");
        }
    }

    @Override
    public String getName() {
        return "tag remove";
    }

    @Override
    public String getHelp() {
        return "Removes a tag. You must be the owner of the tag to use this command!\nUsage: /tag remove name:name";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "name", "The tag to transfer", true)
                .setAutoComplete(true));
    }

    @Override
    public String category() {
        return "Tag";
    }
}
