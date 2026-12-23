package dev.coolbot.bot.interactions.commands.guild;

import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class GuildPrefixCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) {
        GuildConfig gc = GuildsUtils.findGuildByID(ctx.getGuild().getId());
        OptionMapping prefixOption = ctx.getOptions("prefix");
        if (prefixOption == null) {
            ctx.respond("The prefix for this guild is: `" + gc.getPrefix() + "`");
            return;
        }
        String newPrefix = prefixOption.getAsString();

        gc.setPrefix(newPrefix);
        ctx.respond("The prefix for this guild was set to: `" + newPrefix + "`");
        GuildsUtils.updateGuildByConfigObject(gc);
    }

    @Override
    public String getName() {
        return "guild prefix";
    }

    @Override
    public String getHelp() {
        return "Changes the guild prefix to the string in quotes\nUsage: /guild prefix \"<newprefix>\"";
    }

    @Override
    public String category() {
        return "Guild";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "prefix", "The new prefix", true).setMaxLength(5));
    }
}
